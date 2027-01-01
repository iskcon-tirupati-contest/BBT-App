// Quick Sell: the order of titles on a stall's Sell screen, and the titles the admin pins to the top.
import { BadRequestException, Body, Controller, Headers, Post } from '@nestjs/common';
import { access, admin, auth, location, operation, qty, uuid } from './core';
import { stockAsked } from './notifications';

const WINDOW_DAYS = 45;
const MAX_PINS = 12; // one screen of tiles
const TODAY = `date_trunc('day', now() AT TIME ZONE 'Asia/Kolkata') AT TIME ZONE 'Asia/Kolkata'`;

/**
 * Copies per stall and title over the last 45 days, up to yesterday: the order must not move while people are selling.
 * The old accounts fill the days the stall did not sell in the app yet.
 */
export const QUICK_SELL_CTES = `
  recent AS (SELECT s.id, s.location_id, COALESCE(s.client_created_at, s.created_at) AS at FROM live_sales s
    WHERE COALESCE(s.client_created_at, s.created_at) >= ${TODAY} - interval '${WINDOW_DAYS} days' AND COALESCE(s.client_created_at, s.created_at) < ${TODAY}),
  app_days AS (SELECT location_id, count(DISTINCT (at AT TIME ZONE 'Asia/Kolkata')::date)::int AS n FROM recent GROUP BY 1),
  sold AS (SELECT location_id, book_id, sum(q) AS score FROM (
      SELECT r.location_id, l.book_id, l.quantity::numeric AS q FROM recent r JOIN sale_lines l ON l.sale_id=r.id
      UNION ALL
      SELECT h.location_id, h.book_id, h.quantity::numeric / h.days * (${WINDOW_DAYS} - LEAST(${WINDOW_DAYS}, COALESCE(d.n,0)))
        FROM stall_sales_history h LEFT JOIN app_days d USING(location_id)) x GROUP BY 1,2),
  sold_all AS (SELECT book_id, sum(score) AS score FROM sold GROUP BY 1)`;

/** Needs the CTEs above and the joins below; s = stock, b = books. A stall without sales yet follows the other stalls. */
export const QUICK_SELL_COLUMNS = `(pin.book_id IS NOT NULL) AS pinned, round(COALESCE(sold.score,0) / ${WINDOW_DAYS}, 2)::float8 AS per_day,
  row_number() OVER (PARTITION BY s.location_id ORDER BY pin.created_at NULLS LAST, COALESCE(sold.score,0) DESC, COALESCE(sold_all.score,0) DESC, b.title, b.language, b.id)::int AS sell_rank`;
export const QUICK_SELL_JOINS = `LEFT JOIN stall_pins pin ON pin.location_id=s.location_id AND pin.book_id=s.book_id
  LEFT JOIN sold ON sold.location_id=s.location_id AND sold.book_id=s.book_id LEFT JOIN sold_all ON sold_all.book_id=s.book_id`;

@Controller()
export class QuickSellApi {
  /** Admin: keep a title at the top of one stall's Sell screen, or let it go ({locationId, bookId, pinned}). */
  @Post('stalls/pin')
  async pin(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const loc = uuid(b.locationId), book = uuid(b.bookId);
    if (typeof b.pinned !== 'boolean') throw new BadRequestException('pinned must be true or false');
    return operation(a, b, 'stallPin', async (c, id) => {
      await location(c, loc, 'stall');
      await c.query('SELECT id FROM locations WHERE id=$1 FOR UPDATE', [loc]);
      if (b.pinned) {
        if (!(await c.query('SELECT 1 FROM stock WHERE location_id=$1 AND book_id=$2', [loc, book])).rowCount) throw new BadRequestException('This book is not at this stall');
        await c.query('INSERT INTO stall_pins(location_id,book_id,created_by) VALUES($1,$2,$3) ON CONFLICT DO NOTHING', [loc, book, a.id]);
        const n = (await c.query('SELECT count(*)::int AS n FROM stall_pins WHERE location_id=$1', [loc])).rows[0].n;
        if (n > MAX_PINS) throw new BadRequestException(`Only ${MAX_PINS} books can be kept on top. Take one off first.`);
      } else await c.query('DELETE FROM stall_pins WHERE location_id=$1 AND book_id=$2', [loc, book]);
      return { id, pinned: b.pinned };
    });
  }

  /** Seller: tell the admin and the godown which titles the stall needs ({locationId, lines: [{bookId, quantity}]}). */
  @Post('stalls/ask-stock')
  async ask(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h), loc = uuid(b.locationId);
    if (!Array.isArray(b.lines) || !b.lines.length || b.lines.length > 30) throw new BadRequestException('Choose 1 to 30 books');
    const want = new Map<string, number>(b.lines.map((l: any) => [uuid(l?.bookId), qty(l?.quantity)]));
    return operation(a, b, 'askStock', async (c, id) => {
      await access(c, a, loc, ['seller', 'stall_manager']);
      await location(c, loc, 'stall');
      const rows = (await c.query(`SELECT b.id, b.title, b.language, COALESCE(s.quantity,0)::int AS left FROM books b LEFT JOIN stock s ON s.book_id=b.id AND s.location_id=$1
        WHERE b.id=ANY($2::uuid[]) ORDER BY b.title`, [loc, [...want.keys()]])).rows;
      if (rows.length !== want.size) throw new BadRequestException('Unknown book');
      await stockAsked(c, a.id, loc, rows.map(r => ({ ...r, quantity: want.get(r.id)! })));
      return { id, titles: rows.length };
    });
  }
}
