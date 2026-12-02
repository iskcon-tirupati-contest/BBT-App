#!/usr/bin/env python3
"""Transactional BBT opening-stock / price / QR onboarding from the review package.

Usage:
  DATABASE_URL=... python3 tools/onboard_inventory.py --package data/onboarding_review [--dry-run]
  DATABASE_URL=... python3 tools/onboard_inventory.py --package data/onboarding_review --apply

Never invents prices. Unpriced books remain at 0 paise (sale-blocked by API).
Does not create employees. Rolls back the whole transaction on any error.
"""
from __future__ import annotations

import argparse, json, os, sys, uuid
from collections import defaultdict
from pathlib import Path

import psycopg2
import psycopg2.extras

STALL_ORDER = [
    "7th Mile", "GT", "KPM", "KPT", "PAT", "PKN", "PPV", "RTC",
    "SKHT", "SP", "SPL", "SVC", "SVM", "VSR", "ZOO",
]
GODOWN_NAME = "BBT MAIN"
DEFAULT_INCENTIVE_BPS = 400
STANDARD_EFFECTIVE = "2026-09-15"
OFFER_EFFECTIVE = "2026-09-15"  # offer workbook dates unspecified; use list date for storage only
EXPECTED = {
    "godown": 186528,
    "stalls": 8282,
    "combined": 194810,
    "stall_count": 15,
    "standard_prices": 513,
    "offer_prices": 144,
    "qr_total": 27,
    "qr_mapped": 15,
}


def load_package(path: Path):
    def j(name):
        return json.loads((path / name).read_text(encoding="utf-8"))
    return {
        "summary": j("summary.json"),
        "catalog": j("catalog.json"),
        "stock": j("opening_stock.json"),
        "standard": j("standard_prices.json"),
        "offer": j("offer_prices.json"),
        "qr": j("qr_codes.json"),
        "review": j("review.json"),
    }


def reconcile_stock(rows):
    """Sum duplicate (location, sku) quantities; keep source rows for audit."""
    totals = defaultdict(int)
    sources = defaultdict(list)
    for r in rows:
        key = (r["location"], r["sku"])
        qty = int(r["quantity"])
        if qty < 0:
            raise ValueError(f"negative stock {r}")
        totals[key] += qty
        sources[key].append({"source": r.get("source"), "row": r.get("row"), "source_title": r.get("source_title"), "quantity": qty})
    return totals, sources


def report_unmatched(pkg, out_dir: Path):
    out_dir.mkdir(parents=True, exist_ok=True)
    cat = {c["sku"]: c for c in pkg["catalog"]}
    priced = {c["sku"] for c in pkg["catalog"] if (c.get("standard_price_paise") or 0) > 0}
    stock_by_sku = defaultdict(int)
    for r in pkg["stock"]:
        stock_by_sku[r["sku"]] += int(r["quantity"])
    unpriced = []
    for sku, c in cat.items():
        if sku not in priced:
            unpriced.append({
                "sku": sku,
                "title": c.get("title"),
                "language": c.get("language"),
                "category": c.get("category"),
                "opening_units": stock_by_sku.get(sku, 0),
                "standard_price_paise": 0,
            })
    unpriced.sort(key=lambda x: (-x["opening_units"], x["title"] or ""))
    (out_dir / "unpriced_products.json").write_text(json.dumps(unpriced, indent=2, ensure_ascii=False), encoding="utf-8")
    (out_dir / "review_issues.json").write_text(json.dumps(pkg["review"], indent=2, ensure_ascii=False), encoding="utf-8")
    qr_unmapped = [q for q in pkg["qr"] if not q.get("location")]
    (out_dir / "qr_unmapped.json").write_text(json.dumps(qr_unmapped, indent=2, ensure_ascii=False), encoding="utf-8")
    summary = {
        "catalog_variants": len(cat),
        "priced_variants": len(priced),
        "unpriced_variants": len(unpriced),
        "unpriced_opening_units": sum(x["opening_units"] for x in unpriced),
        "review_issues": len(pkg["review"]),
        "qr_unmapped": len(qr_unmapped),
    }
    (out_dir / "admin_review_summary.json").write_text(json.dumps(summary, indent=2), encoding="utf-8")
    return summary


def apply(conn, pkg, actor_id: str, dry_run: bool):
    cur = conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor)
    batch_id = str(uuid.uuid4())
    audit = {
        "kind": "launch_onboarding",
        "package_summary": pkg["summary"],
        "batch_id": batch_id,
    }

    # Guard: refuse if business stock already present
    cur.execute("SELECT count(*) AS n FROM stock")
    if cur.fetchone()["n"]:
        raise RuntimeError("Refusing import: stock table is not empty (opening stock already present)")
    cur.execute("SELECT count(*) AS n FROM inventory_movements")
    if cur.fetchone()["n"]:
        raise RuntimeError("Refusing import: inventory_movements not empty")
    cur.execute("SELECT count(*) AS n FROM locations WHERE active")
    if cur.fetchone()["n"]:
        raise RuntimeError("Refusing import: locations already exist")

    # Locations
    loc_ids = {}
    cur.execute(
        "INSERT INTO locations(name, kind) VALUES (%s,'godown') RETURNING id",
        (GODOWN_NAME,),
    )
    loc_ids[GODOWN_NAME] = str(cur.fetchone()["id"])
    for name in STALL_ORDER:
        cur.execute(
            "INSERT INTO locations(name, kind) VALUES (%s,'stall') RETURNING id",
            (name,),
        )
        loc_ids[name] = str(cur.fetchone()["id"])

    # Catalog books
    book_ids = {}
    for c in pkg["catalog"]:
        price = int(c.get("standard_price_paise") or 0)
        if price < 0:
            raise ValueError(f"negative catalog price {c}")
        cur.execute(
            """INSERT INTO books(sku, title, language, price_paise)
               VALUES (%s,%s,%s,%s) RETURNING id""",
            (c["sku"], c["title"], c.get("language") or "Unspecified", price),
        )
        book_ids[c["sku"]] = str(cur.fetchone()["id"])

    # Standard / offer price lists (seeded by migration 003; recreate if absent)
    cur.execute(
        """INSERT INTO price_lists(name, active) VALUES ('STANDARD', true)
           ON CONFLICT (name) DO UPDATE SET active=true
           RETURNING id"""
    )
    standard_list = str(cur.fetchone()["id"])
    cur.execute(
        """INSERT INTO price_lists(name, active) VALUES ('OFFER', false)
           ON CONFLICT (name) DO UPDATE SET active=false
           RETURNING id"""
    )
    offer_list = str(cur.fetchone()["id"])

    std_count = 0
    for p in pkg["standard"]:
        sku = p["sku"]
        if sku not in book_ids:
            raise RuntimeError(f"standard price sku missing from catalog: {sku}")
        paise = int(p["price_paise"])
        if paise <= 0:
            raise RuntimeError(f"standard price must be positive: {p}")
        eff = p.get("effective_from") or STANDARD_EFFECTIVE
        cur.execute(
            """INSERT INTO product_prices(price_list_id, book_id, price_paise, effective_from)
               VALUES (%s,%s,%s,%s)
               ON CONFLICT (price_list_id, book_id, effective_from) DO NOTHING""",
            (standard_list, book_ids[sku], paise, eff),
        )
        std_count += 1

    off_count = 0
    for p in pkg["offer"]:
        sku = p["sku"]
        if sku not in book_ids:
            raise RuntimeError(f"offer price sku missing from catalog: {sku}")
        paise = int(p["price_paise"])
        if paise < 0:
            raise RuntimeError(f"negative offer price {p}")
        eff = p.get("effective_from") or OFFER_EFFECTIVE
        cur.execute(
            """INSERT INTO product_prices(price_list_id, book_id, price_paise, effective_from)
               VALUES (%s,%s,%s,%s)
               ON CONFLICT (price_list_id, book_id, effective_from) DO NOTHING""",
            (offer_list, book_ids[sku], paise, eff),
        )
        off_count += 1

    # Opening stock (reconciled)
    totals, sources = reconcile_stock(pkg["stock"])
    # audit batch
    cur.execute(
        """INSERT INTO import_batches(id, source_name, source_sha256, kind, status, created_by)
           VALUES (%s,%s,%s,'godown_stock','applied',%s)""",
        (
            batch_id,
            "BBT_onboarding_review/opening_stock.json",
            pkg["summary"].get("source_sha256", {}).get("CLOSING STOCK(1).xlsx", "review-package"),
            actor_id,
        ),
    )

    godown_units = stall_units = 0
    location_totals = defaultdict(int)
    row_num = 0
    for (location, sku), qty in sorted(totals.items()):
        if location not in loc_ids:
            raise RuntimeError(f"unknown location in stock: {location}")
        if sku not in book_ids:
            raise RuntimeError(f"stock sku missing from catalog: {sku}")
        if qty == 0:
            continue
        lid = loc_ids[location]
        bid = book_ids[sku]
        row_num += 1
        cur.execute(
            """INSERT INTO import_rows(batch_id, row_number, raw_data, normalized_data)
               VALUES (%s,%s,%s,%s)""",
            (
                batch_id,
                row_num,
                json.dumps({"location": location, "sku": sku, "sources": sources[(location, sku)]}),
                json.dumps({"items": [{"bookId": bid, "locationId": lid, "quantity": qty}]}),
            ),
        )
        # movement + stock
        cur.execute(
            """INSERT INTO stock(location_id, book_id, quantity) VALUES (%s,%s,%s)
               ON CONFLICT (location_id, book_id) DO UPDATE
               SET quantity = stock.quantity + EXCLUDED.quantity""",
            (lid, bid, qty),
        )
        cur.execute(
            """INSERT INTO inventory_movements(location_id, book_id, delta, kind, reference_id, actor_id)
               VALUES (%s,%s,%s,'adjustment',%s,%s)""",
            (lid, bid, qty, batch_id, actor_id),
        )
        location_totals[location] += qty
        if location == GODOWN_NAME:
            godown_units += qty
        else:
            stall_units += qty

    # QR codes — mapped stalls as books purpose; unmapped staged with purpose other, no location
    qr_mapped = qr_unmapped = 0
    for q in pkg["qr"]:
        ident = q["qr_identifier"]
        loc = q.get("location")
        purpose = q.get("purpose") or ("books" if loc else "other")
        lid = loc_ids.get(loc) if loc else None
        if loc and lid is None:
            raise RuntimeError(f"QR location not found: {loc}")
        cur.execute(
            """INSERT INTO payment_qr_codes(qr_identifier, location_id, purpose, upi_id)
               VALUES (%s,%s,%s,NULL)""",
            (ident, lid, purpose),
        )
        if lid:
            qr_mapped += 1
        else:
            qr_unmapped += 1

    # Default incentive 4%
    cur.execute(
        """INSERT INTO incentive_rules(rate_bps, effective_from, created_by)
           VALUES (%s,%s,%s)
           ON CONFLICT (effective_from) DO UPDATE SET rate_bps=EXCLUDED.rate_bps""",
        (DEFAULT_INCENTIVE_BPS, "2026-01-01", actor_id),
    )

    # Validate expected totals
    if godown_units != EXPECTED["godown"]:
        raise RuntimeError(f"godown units {godown_units} != {EXPECTED['godown']}")
    if stall_units != EXPECTED["stalls"]:
        raise RuntimeError(f"stall units {stall_units} != {EXPECTED['stalls']}")
    if godown_units + stall_units != EXPECTED["combined"]:
        raise RuntimeError("combined mismatch")
    if len(STALL_ORDER) != EXPECTED["stall_count"]:
        raise RuntimeError("stall count mismatch")
    if std_count != EXPECTED["standard_prices"]:
        raise RuntimeError(f"standard prices {std_count} != {EXPECTED['standard_prices']}")
    if off_count != EXPECTED["offer_prices"]:
        raise RuntimeError(f"offer prices {off_count} != {EXPECTED['offer_prices']}")
    if qr_mapped + qr_unmapped != EXPECTED["qr_total"]:
        raise RuntimeError("qr total mismatch")
    if qr_mapped != EXPECTED["qr_mapped"]:
        raise RuntimeError(f"qr mapped {qr_mapped} != {EXPECTED['qr_mapped']}")

    # Ledger reconciliation
    cur.execute(
        """SELECT CASE WHEN NOT EXISTS (
             SELECT 1 FROM (
               SELECT location_id, book_id, coalesce(sum(delta),0) AS moved
               FROM inventory_movements GROUP BY 1,2
             ) m FULL OUTER JOIN stock s USING (location_id, book_id)
             WHERE coalesce(s.quantity,0) IS DISTINCT FROM coalesce(m.moved,0)
           ) THEN true ELSE false END AS ok"""
    )
    if not cur.fetchone()["ok"]:
        raise RuntimeError("stock/ledger mismatch")

    result = {
        "batch_id": batch_id,
        "locations": len(loc_ids),
        "products": len(book_ids),
        "godown_units": godown_units,
        "stall_units": stall_units,
        "combined_units": godown_units + stall_units,
        "location_totals": dict(location_totals),
        "standard_prices": std_count,
        "offer_prices": off_count,
        "qr_mapped": qr_mapped,
        "qr_unmapped": qr_unmapped,
        "audit": audit,
    }

    if dry_run:
        conn.rollback()
        result["dry_run"] = True
        result["committed"] = False
    else:
        conn.commit()
        result["dry_run"] = False
        result["committed"] = True
    return result


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--package", type=Path, required=True)
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--apply", action="store_true")
    ap.add_argument("--report-dir", type=Path, default=Path("/tmp/bbt_onboarding_reports"))
    args = ap.parse_args()
    if args.apply == args.dry_run:
        # default to dry-run if neither/both confusing — require exactly one intent
        if not args.apply and not args.dry_run:
            args.dry_run = True
        elif args.apply and args.dry_run:
            print("Choose only one of --dry-run or --apply", file=sys.stderr)
            return 2

    url = os.environ.get("DATABASE_URL")
    if not url:
        print("DATABASE_URL required", file=sys.stderr)
        return 2

    pkg = load_package(args.package)
    review_summary = report_unmatched(pkg, args.report_dir)
    print(json.dumps({"admin_review": review_summary}, indent=2))

    conn = psycopg2.connect(url)
    conn.autocommit = False
    try:
        with conn.cursor(cursor_factory=psycopg2.extras.RealDictCursor) as cur:
            cur.execute("SELECT id FROM staff WHERE role='super_admin' AND active ORDER BY username LIMIT 1")
            row = cur.fetchone()
            if not row:
                raise RuntimeError("No active super_admin to attribute import audit")
            actor_id = str(row["id"])
        result = apply(conn, pkg, actor_id, dry_run=args.dry_run)
        print(json.dumps(result, indent=2, default=str))
        return 0
    except Exception as e:
        conn.rollback()
        print(f"ERROR: {e}", file=sys.stderr)
        return 1
    finally:
        conn.close()


if __name__ == "__main__":
    sys.exit(main())
