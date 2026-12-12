// Books, one place for everything about a title: its page (details, prices, barcodes, stock) for the admin Books
// section, the list of switched-off titles, and creating a title together with its price and barcode in one step.
import { Body, Controller, Get, Post, Headers, Param, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { pool, uuid, str, qty, auth, admin, operation } from './core';
import { BOOK_BY_CODE, barcodeCandidates, normalizeCode } from './checkout';

const IST_TODAY = `(now() AT TIME ZONE 'Asia/Kolkata')::date`;

@Controller()
export class BooksApi {
  /** Everything about one title. Admin and auditor. */
  @Get('books/:id/detail')
  async detail(@Headers('authorization') h: string, @Param('id') raw: string) {
    const a = await auth(h);
    if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException();
    const id = uuid(raw);
    const book = (await pool.query(`SELECT b.id, b.sku, b.isbn, b.title, b.language, b.edition, b.active, b.price_paise AS book_price_paise,
        coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
          WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=${IST_TODAY} ORDER BY pp.effective_from DESC LIMIT 1), b.price_paise) AS effective_price_paise
      FROM books b WHERE b.id=$1`, [id])).rows[0];
    if (!book) throw new NotFoundException('Unknown book');
    const prices = (await pool.query(`SELECT pp.price_paise, pp.effective_from::text AS effective_from, pp.effective_from > ${IST_TODAY} AS upcoming
      FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id WHERE pp.book_id=$1 AND pl.name='STANDARD'
      ORDER BY pp.effective_from DESC LIMIT 50`, [id])).rows;
    const linked = (await pool.query(`SELECT bc.code, bc.created_at, s.username AS added_by FROM book_barcodes bc LEFT JOIN staff s ON s.id=bc.created_by
      WHERE bc.book_id=$1 ORDER BY bc.created_at`, [id])).rows.map((r: any) => ({ ...r, removable: true }));
    const isbn = book.isbn ? String(book.isbn).toUpperCase().replace(/[^0-9A-Z]/g, '') : '';
    const barcodes = isbn && !linked.some((r: any) => r.code === isbn) ? [{ code: isbn, created_at: null, added_by: null, removable: false }, ...linked] : linked;
    const stock = (await pool.query(`SELECT l.id AS location_id, l.name, l.kind, s.quantity FROM stock s JOIN locations l ON l.id=s.location_id
      WHERE s.book_id=$1 AND s.quantity>0 ORDER BY (l.kind='godown') DESC, l.name`, [id])).rows;
    return { book, prices, barcodes, stock };
  }

  /** Titles that were switched off (admin), so they can be found and switched back on. */
  @Get('books/inactive')
  async inactive(@Headers('authorization') h: string) {
    admin(await auth(h));
    return (await pool.query(`SELECT b.id, b.sku, b.isbn, b.title, b.language, b.active, b.price_paise AS book_price_paise,
        ARRAY(SELECT code FROM book_barcodes WHERE book_id=b.id) AS barcodes,
        coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='godown'),0)::int AS godown_qty,
        coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='stall'),0)::int AS stall_qty
      FROM books b WHERE NOT b.active ORDER BY b.title, b.language LIMIT 2000`)).rows;
  }

  /** New title with optional price (from today) and optional barcode, all or nothing. */
  @Post('books/create')
  async create(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const sku = str(b.sku, 64), title = str(b.title), language = str(b.language, 60);
    const isbn = b.isbn ? str(b.isbn, 32) : null;
    const price = b.pricePaise === undefined || b.pricePaise === null || b.pricePaise === 0 ? 0 : qty(b.pricePaise, 1);
    const code = b.barcode ? normalizeCode(b.barcode) : null;
    return operation(a, b, 'bookCreate', async (c, id) => {
      if ((await c.query('SELECT 1 FROM books WHERE lower(sku)=lower($1)', [sku])).rowCount) throw new ConflictException(`SKU ${sku} is already used`);
      if (code) {
        const taken = (await c.query(BOOK_BY_CODE + ' LIMIT 1', [barcodeCandidates(code)])).rows[0];
        if (taken) throw new ConflictException(`Barcode already linked to ${taken.title}`);
      }
      const book = (await c.query('INSERT INTO books(sku,isbn,title,language,price_paise) VALUES($1,$2,$3,$4,$5) RETURNING id,sku,isbn,title,language,price_paise,active',
        [sku, isbn, title, language, price])).rows[0];
      if (price > 0) await c.query(`INSERT INTO product_prices(price_list_id,book_id,price_paise,effective_from) SELECT id,$1,$2,${IST_TODAY} FROM price_lists WHERE name='STANDARD'`, [book.id, price]);
      if (code) await c.query('INSERT INTO book_barcodes(code,book_id,created_by) VALUES($1,$2,$3)', [code, book.id, a.id]);
      return { id, book, barcode: code };
    });
  }
}

