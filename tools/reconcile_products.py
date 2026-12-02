#!/usr/bin/env python3
"""Audited product-identity reconciliation for unpriced duplicate / abbreviated titles.

Merges unambiguous unpriced book rows into existing standard-priced books.
Preserves stock quantities, inventory movements and location totals.
Does not invent prices. Does not disable unpriced-sale protection.

Usage:
  DATABASE_URL=... python3 tools/reconcile_products.py --candidates [--out DIR]
  DATABASE_URL=... python3 tools/reconcile_products.py --dry-run
  DATABASE_URL=... python3 tools/reconcile_products.py --apply
"""
from __future__ import annotations

import argparse, hashlib, json, os, re, sys, unicodedata, uuid
from collections import defaultdict
from pathlib import Path

import psycopg2
import psycopg2.extras


def norm(s: str) -> str:
    s = unicodedata.normalize("NFKC", s or "")
    s = s.upper().replace("&", " AND ")
    s = re.sub(r"[^A-Z0-9]+", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def load_books(cur):
    cur.execute(
        """
        SELECT b.id, b.sku, b.title, b.language, b.price_paise, b.active,
               coalesce((
                 SELECT pp.price_paise FROM product_prices pp
                 JOIN price_lists pl ON pl.id=pp.price_list_id
                 WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active
                 ORDER BY pp.effective_from DESC LIMIT 1
               ), b.price_paise) AS effective_price_paise
        FROM books b
        """
    )
    return list(cur.fetchall())


def stock_totals(cur, book_id):
    cur.execute(
        """
        SELECT coalesce(sum(quantity) FILTER (WHERE l.kind='godown'),0) AS godown,
               coalesce(sum(quantity) FILTER (WHERE l.kind='stall'),0) AS stalls
        FROM stock s JOIN locations l ON l.id=s.location_id
        WHERE s.book_id=%s
        """,
        (book_id,),
    )
    row = cur.fetchone()
    return int(row["godown"]), int(row["stalls"])


def classify(books):
    """Return auto merges and review candidates. Auto only when demonstrably unambiguous."""
    priced = [b for b in books if int(b["effective_price_paise"] or 0) > 0 and b["active"]]
    unpriced = [b for b in books if int(b["effective_price_paise"] or 0) <= 0]
    priced_by_lang = defaultdict(list)
    for b in priced:
        priced_by_lang[b["language"]].append(b)

    auto = []
    review = []

    def one_by_title_norm(lang, predicate, reason, confidence):
        matches = [p for p in priced_by_lang.get(lang, []) if predicate(p)]
        return matches, reason, confidence

    for u in unpriced:
        lang = u["language"]
        sn = norm(u["title"])
        candidates = []

        # 1) Exact normalized title
        for p in priced_by_lang.get(lang, []):
            if norm(p["title"]) == sn:
                candidates.append((100, "exact_norm", p))

        # 2) hard Bound ↔ hard / soft Bound ↔ soft
        sn_hb = re.sub(r"\b(HARD|SOFT)\s+BOUND\b", r"\1", sn)
        sn_hb = re.sub(r"\s+", " ", sn_hb).strip()
        for p in priced_by_lang.get(lang, []):
            tn = re.sub(r"\b(HARD|SOFT)\s+BOUND\b", r"\1", norm(p["title"]))
            tn = re.sub(r"\s+", " ", tn).strip()
            if sn_hb == tn and sn != norm(p["title"]):
                candidates.append((98, "bound_spelling", p))

        # 3) ignore trailing BOUND token equivalence already covered; also HARD BOUND vs HARD
        sn_nb = re.sub(r"\bBOUND\b", "", sn)
        sn_nb = re.sub(r"\s+", " ", sn_nb).strip()
        for p in priced_by_lang.get(lang, []):
            tn = re.sub(r"\bBOUND\b", "", norm(p["title"]))
            tn = re.sub(r"\s+", " ", tn).strip()
            if sn_nb == tn:
                candidates.append((97, "ignore_bound_token", p))

        # 4) BG BIG / BG SMALL → Bhagavad Gita As It Is (BIG|SMALL)
        m = re.fullmatch(r"BG (BIG|SMALL)", sn)
        if m:
            size = m.group(1)
            for p in priced_by_lang.get(lang, []):
                tn = norm(p["title"])
                if "BHAGAVAD GITA AS IT IS" in tn and size in tn and "DELUXE" not in tn:
                    candidates.append((96, "bg_size_abbrev", p))

        # 5) SSR / TQK exact abbreviations
        if sn == "SSR":
            for p in priced_by_lang.get(lang, []):
                tn = norm(p["title"])
                if tn == "SCIENCE OF SELF REALIZATION" or (
                    "SCIENCE OF SELF" in tn and "REALIZ" in tn
                ):
                    candidates.append((95, "ssr_abbrev", p))
        if sn == "TQK":
            for p in priced_by_lang.get(lang, []):
                if norm(p["title"]) == "TEACHINGS OF QUEEN KUNTI":
                    candidates.append((95, "tqk_abbrev", p))

        # 6) RFC children ramayana
        if "RFC" in sn and "RAMAYAN" in sn:
            for p in priced_by_lang.get(lang, []):
                tn = norm(p["title"])
                if "RFC" in tn and "RAMAYAN" in tn and "CHILDREN" in tn:
                    candidates.append((95, "rfc_abbrev", p))

        # 7) Stories of Krishna 4vol variants / KRISHNA 4 VOL SET
        if (
            re.search(r"\b4\s*VOL\b", sn)
            and "KRISHNA" in sn
            and ("STORIES" in sn or sn.startswith("KRISHNA 4"))
        ):
            for p in priced_by_lang.get(lang, []):
                tn = norm(p["title"])
                if "STORIES OF KRISHNA" in tn and "4" in tn and "VOL" in tn:
                    candidates.append((95, "krishna_4vol", p))

        # 8) Light of Bhagavata spelling (BHAGVATHA / BHAGAVATHA)
        if re.match(r"LIGHT OF BHAG[AV]+THA$", sn):
            for p in priced_by_lang.get(lang, []):
                if norm(p["title"]) == "LIGHT OF BHAGAVATA":
                    candidates.append((94, "light_spelling", p))

        # 9) MAHABHARATAM → Mahabharata (spelling only; not illustrated variants)
        if sn in ("MAHABHARATAM", "MAHABHARATA") and "ILLUSTRATED" not in sn:
            for p in priced_by_lang.get(lang, []):
                tn = norm(p["title"])
                if tn == "MAHABHARATA" and "ILLUSTRATED" not in tn and "CHILDREN" not in tn:
                    candidates.append((93, "mahabharata_spelling", p))

        # Deduplicate by target id keeping highest confidence
        best = {}
        for conf, reason, p in candidates:
            k = str(p["id"])
            if k not in best or conf > best[k][0]:
                best[k] = (conf, reason, p)
        ranked = sorted(best.values(), key=lambda x: -x[0])

        entry = {
            "source_id": str(u["id"]),
            "source_sku": u["sku"],
            "source_title": u["title"],
            "language": lang,
            "matches": [
                {
                    "target_id": str(p["id"]),
                    "target_sku": p["sku"],
                    "target_title": p["title"],
                    "standard_price_paise": int(p["effective_price_paise"]),
                    "confidence": conf,
                    "reason": reason,
                }
                for conf, reason, p in ranked[:5]
            ],
        }

        if not ranked:
            continue
        top_conf, top_reason, top_p = ranked[0]
        # Unambiguous: single target at top confidence band, known safe reasons
        safe = {
            "exact_norm",
            "bound_spelling",
            "ignore_bound_token",
            "bg_size_abbrev",
            "ssr_abbrev",
            "tqk_abbrev",
            "rfc_abbrev",
            "krishna_4vol",
            "light_spelling",
            "mahabharata_spelling",
        }
        second = ranked[1][0] if len(ranked) > 1 else 0
        if top_reason in safe and top_conf >= 93 and (len(ranked) == 1 or second <= top_conf - 10):
            # Reject language-less / exotic languages without priced peer already handled
            entry["auto"] = True
            auto.append(entry)
        else:
            entry["auto"] = False
            review.append(entry)

    return auto, review


def location_qty_map(cur):
    cur.execute(
        """
        SELECT l.name, coalesce(sum(s.quantity),0) AS qty
        FROM locations l LEFT JOIN stock s ON s.location_id=l.id
        GROUP BY l.name ORDER BY l.name
        """
    )
    return {r["name"]: int(r["qty"]) for r in cur.fetchall()}


def ledger_ok(cur) -> bool:
    cur.execute(
        """
        SELECT CASE WHEN NOT EXISTS (
          SELECT 1 FROM (
            SELECT location_id, book_id, coalesce(sum(delta),0) AS moved
            FROM inventory_movements GROUP BY 1,2
          ) m FULL OUTER JOIN stock s USING (location_id, book_id)
          WHERE coalesce(s.quantity,0) IS DISTINCT FROM coalesce(m.moved,0)
        ) THEN true ELSE false END AS ok
        """
    )
    return bool(cur.fetchone()["ok"])


def merge_one(cur, source_id, target_id, batch_id, actor_id, row_number):
    cur.execute("SELECT id, sku, title, language, price_paise, active FROM books WHERE id=%s FOR UPDATE", (source_id,))
    src = cur.fetchone()
    cur.execute("SELECT id, sku, title, language, price_paise, active FROM books WHERE id=%s FOR UPDATE", (target_id,))
    tgt = cur.fetchone()
    if not src or not tgt:
        raise RuntimeError(f"missing books {source_id}->{target_id}")
    if src["language"] != tgt["language"]:
        raise RuntimeError(f"language mismatch {src['sku']} -> {tgt['sku']}")
    # Target must be priced via list or book price
    cur.execute(
        """
        SELECT coalesce((
          SELECT pp.price_paise FROM product_prices pp
          JOIN price_lists pl ON pl.id=pp.price_list_id
          WHERE pp.book_id=%s AND pl.name='STANDARD' AND pl.active
          ORDER BY pp.effective_from DESC LIMIT 1
        ), b.price_paise) AS p
        FROM books b WHERE b.id=%s
        """,
        (target_id, target_id),
    )
    if int(cur.fetchone()["p"] or 0) <= 0:
        raise RuntimeError(f"target unpriced {tgt['sku']}")
    cur.execute(
        """
        SELECT coalesce((
          SELECT pp.price_paise FROM product_prices pp
          JOIN price_lists pl ON pl.id=pp.price_list_id
          WHERE pp.book_id=%s AND pl.name='STANDARD' AND pl.active AND pp.price_paise>0
          ORDER BY pp.effective_from DESC LIMIT 1
        ), 0) AS p FROM books b WHERE b.id=%s
        """,
        (source_id, source_id),
    )
    if int(cur.fetchone()["p"] or 0) > 0:
        raise RuntimeError(f"source unexpectedly priced {src['sku']}")

    # Merge stock
    cur.execute("SELECT location_id, quantity FROM stock WHERE book_id=%s FOR UPDATE", (source_id,))
    src_stock = list(cur.fetchall())
    moved_units = 0
    for row in src_stock:
        lid, qty = row["location_id"], int(row["quantity"])
        moved_units += qty
        cur.execute(
            """
            INSERT INTO stock(location_id, book_id, quantity) VALUES (%s,%s,%s)
            ON CONFLICT (location_id, book_id)
            DO UPDATE SET quantity = stock.quantity + EXCLUDED.quantity
            """,
            (lid, target_id, qty),
        )
        cur.execute("DELETE FROM stock WHERE location_id=%s AND book_id=%s", (lid, source_id))

    # Repoint ledger (preserve deltas)
    cur.execute(
        "UPDATE inventory_movements SET book_id=%s WHERE book_id=%s",
        (target_id, source_id),
    )
    mov_updated = cur.rowcount

    # Repoint non-sale references if any
    cur.execute("UPDATE product_barcodes SET book_id=%s WHERE book_id=%s", (target_id, source_id))
    cur.execute(
        """
        INSERT INTO product_aliases(source, alias, book_id)
        VALUES ('reconcile', %s, %s)
        ON CONFLICT (source, alias) DO UPDATE SET book_id=EXCLUDED.book_id
        """,
        (src["sku"], target_id),
    )
    cur.execute(
        """
        INSERT INTO product_aliases(source, alias, book_id)
        VALUES ('reconcile_title', %s, %s)
        ON CONFLICT (source, alias) DO UPDATE SET book_id=EXCLUDED.book_id
        """,
        (f"{src['language']}::{src['title']}", target_id),
    )

    # Deactivate source identity; keep row for historical SKU uniqueness
    cur.execute(
        "UPDATE books SET active=false, title=%s WHERE id=%s",
        (f"[MERGED into {tgt['sku']}] {src['title']}", source_id),
    )

    cur.execute(
        """
        INSERT INTO import_rows(batch_id, row_number, raw_data, normalized_data)
        VALUES (%s,%s,%s,%s)
        """,
        (
            batch_id,
            row_number,
            json.dumps(
                {
                    "source_sku": src["sku"],
                    "source_title": src["title"],
                    "source_language": src["language"],
                    "target_sku": tgt["sku"],
                    "target_title": tgt["title"],
                }
            ),
            json.dumps(
                {
                    "source_id": source_id,
                    "target_id": target_id,
                    "units_moved": moved_units,
                    "movements_repointed": mov_updated,
                    "actor_id": actor_id,
                }
            ),
        ),
    )
    return moved_units, mov_updated


def apply_merges(conn, autos, dry_run: bool):
    cur = conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor)
    before = location_qty_map(cur)
    before_total = sum(before.values())
    if before_total != 194810:
        raise RuntimeError(f"refusing: combined stock {before_total} != 194810")

    cur.execute("SELECT id FROM staff WHERE role='super_admin' AND active ORDER BY username LIMIT 1")
    admin = cur.fetchone()
    if not admin:
        raise RuntimeError("no super_admin")
    actor_id = str(admin["id"])

    payload = json.dumps(
        [{"source": a["source_sku"], "target": a["matches"][0]["target_sku"], "reason": a["matches"][0]["reason"]} for a in autos],
        sort_keys=True,
    )
    digest = hashlib.sha256(payload.encode()).hexdigest()
    batch_id = str(uuid.uuid4())
    cur.execute(
        """
        INSERT INTO import_batches(id, source_name, source_sha256, kind, status, created_by)
        VALUES (%s,%s,%s,'product_reconcile','applied',%s)
        """,
        (batch_id, "product_reconcile_auto", digest, actor_id),
    )

    total_units = 0
    applied = []
    for i, a in enumerate(autos, 1):
        tgt = a["matches"][0]
        units, movs = merge_one(cur, a["source_id"], tgt["target_id"], batch_id, actor_id, i)
        total_units += units
        applied.append(
            {
                "source_sku": a["source_sku"],
                "source_title": a["source_title"],
                "language": a["language"],
                "target_sku": tgt["target_sku"],
                "target_title": tgt["target_title"],
                "standard_price_paise": tgt["standard_price_paise"],
                "confidence": tgt["confidence"],
                "reason": tgt["reason"],
                "units_moved": units,
                "movements_repointed": movs,
            }
        )

    after = location_qty_map(cur)
    after_total = sum(after.values())
    if after != before:
        raise RuntimeError(f"location totals changed: before={before} after={after}")
    if after_total != 194810:
        raise RuntimeError(f"combined stock changed to {after_total}")
    if not ledger_ok(cur):
        raise RuntimeError("stock/ledger mismatch after merge")

    # Count remaining unpriced with stock
    cur.execute(
        """
        SELECT count(*) AS books,
               coalesce(sum(s.quantity),0) AS units
        FROM books b
        LEFT JOIN stock s ON s.book_id=b.id
        WHERE b.active AND coalesce((
          SELECT pp.price_paise FROM product_prices pp
          JOIN price_lists pl ON pl.id=pp.price_list_id
          WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active
          ORDER BY pp.effective_from DESC LIMIT 1
        ), b.price_paise) <= 0
        """
    )
    rem = cur.fetchone()

    result = {
        "batch_id": batch_id,
        "merges": len(applied),
        "units_moved": total_units,
        "combined_stock": after_total,
        "location_totals": after,
        "remaining_active_unpriced_books": int(rem["books"]),
        "remaining_unpriced_units": int(rem["units"]),
        "applied": applied,
        "dry_run": dry_run,
    }
    if dry_run:
        conn.rollback()
        result["committed"] = False
    else:
        conn.commit()
        result["committed"] = True
    return result


def remaining_unpriced_report(cur, out_dir: Path):
    out_dir.mkdir(parents=True, exist_ok=True)
    cur.execute(
        """
        WITH priced AS (
          SELECT b.id,
                 coalesce((
                   SELECT pp.price_paise FROM product_prices pp
                   JOIN price_lists pl ON pl.id=pp.price_list_id
                   WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active
                   ORDER BY pp.effective_from DESC LIMIT 1
                 ), b.price_paise) AS eff
          FROM books b WHERE b.active
        )
        SELECT b.sku, b.title, b.language,
               coalesce(sum(s.quantity) FILTER (WHERE l.kind='stall'),0) AS stall_units,
               coalesce(sum(s.quantity) FILTER (WHERE l.kind='godown'),0) AS godown_units,
               coalesce(sum(s.quantity),0) AS total_units
        FROM books b
        JOIN priced p ON p.id=b.id
        LEFT JOIN stock s ON s.book_id=b.id
        LEFT JOIN locations l ON l.id=s.location_id
        WHERE p.eff <= 0
        GROUP BY b.sku, b.title, b.language
        HAVING coalesce(sum(s.quantity),0) > 0
        ORDER BY stall_units DESC, godown_units DESC, b.title
        """
    )
    rows = [dict(r) for r in cur.fetchall()]
    for r in rows:
        for k in ("stall_units", "godown_units", "total_units"):
            r[k] = int(r[k])
    stall = [r for r in rows if r["stall_units"] > 0]
    (out_dir / "remaining_unpriced_with_stock.json").write_text(json.dumps(rows, indent=2), encoding="utf-8")
    (out_dir / "remaining_unpriced_stall_stock.json").write_text(json.dumps(stall, indent=2), encoding="utf-8")
    summary = {
        "unpriced_with_stock": len(rows),
        "unpriced_units": sum(r["total_units"] for r in rows),
        "stall_stocked_unpriced": len(stall),
        "stall_unpriced_units": sum(r["stall_units"] for r in stall),
    }
    (out_dir / "remaining_unpriced_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary, stall, rows


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--candidates", action="store_true")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--apply", action="store_true")
    ap.add_argument("--out", type=Path, default=Path("/tmp/bbt_reconcile_reports"))
    args = ap.parse_args()
    if sum([args.candidates, args.dry_run, args.apply]) != 1:
        print("Choose exactly one of --candidates, --dry-run, --apply", file=sys.stderr)
        return 2
    url = os.environ.get("DATABASE_URL")
    if not url:
        print("DATABASE_URL required", file=sys.stderr)
        return 2

    conn = psycopg2.connect(url)
    conn.autocommit = False
    try:
        with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            books = load_books(cur)
            # attach stock for reporting
            autos, review = classify(books)
            for lst in (autos, review):
                for e in lst:
                    g, s = stock_totals(cur, e["source_id"])
                    e["godown_qty"] = g
                    e["stall_qty"] = s
            autos.sort(key=lambda e: (-e["stall_qty"], -e["godown_qty"]))
            review.sort(key=lambda e: (-e["stall_qty"], -e["godown_qty"]))

            args.out.mkdir(parents=True, exist_ok=True)
            (args.out / "auto_merges.json").write_text(json.dumps(autos, indent=2), encoding="utf-8")
            (args.out / "review_candidates.json").write_text(json.dumps(review, indent=2), encoding="utf-8")

            if args.candidates:
                print(
                    json.dumps(
                        {
                            "auto_merges": len(autos),
                            "auto_units": sum(e["stall_qty"] + e["godown_qty"] for e in autos),
                            "review_candidates": len(review),
                            "out": str(args.out),
                        },
                        indent=2,
                    )
                )
                return 0

            if not autos:
                print(json.dumps({"merges": 0, "message": "no auto merges"}, indent=2))
                return 0

            result = apply_merges(conn, autos, dry_run=args.dry_run)
            # reports from same connection only if committed; else re-query rolled back state
            if args.apply:
                with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur2:
                    summary, stall, rows = remaining_unpriced_report(cur2, args.out)
                result["remaining"] = summary
            else:
                # after rollback, remaining is pre-state minus would-be; still write candidate files
                result["remaining"] = None
            (args.out / ("apply_result.json" if args.apply else "dry_run_result.json")).write_text(
                json.dumps(result, indent=2, default=str), encoding="utf-8"
            )
            print(json.dumps({k: result[k] for k in result if k != "applied"}, indent=2, default=str))
            print(json.dumps({"applied_sample": result["applied"][:10]}, indent=2, default=str))
            return 0
    except Exception as e:
        conn.rollback()
        print(f"ERROR: {e}", file=sys.stderr)
        return 1
    finally:
        conn.close()


if __name__ == "__main__":
    sys.exit(main())
