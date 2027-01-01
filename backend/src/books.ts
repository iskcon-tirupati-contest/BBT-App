// Books, one place for everything about a title: its page (details, prices, barcodes, stock) for the admin Books
// section, the list of switched-off titles, and creating a title together with its price and barcode in one step.
import { Body, Controller, Get, Post, Headers, Param, Res, BadRequestException, ConflictException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { randomUUID } from 'node:crypto';
import { mkdirSync, writeFileSync, readFileSync, existsSync } from 'node:fs';
import { join } from 'node:path';
import { pool, uuid, str, price as priceOf, auth, admin, operation } from './core';
import { BOOK_BY_CODE, barcodeCandidates, normalizeCode } from './checkout';

const IST_TODAY = `(now() AT TIME ZONE 'Asia/Kolkata')::date`;
const COVER_DIR = process.env.COVER_DIR || join(process.cwd(), 'uploads', 'covers');
const MAX_COVER = 1_500_000;

/** Stores a base64 JPEG cover on disk and returns its id. */
function saveCover(b64: any): string {
  if (typeof b64 !== 'string' || b64.length < 100) throw new BadRequestException('Cover photo required');
  const buf = Buffer.from(b64.replace(/^data:image\/jpeg;base64,/, ''), 'base64');
  if (buf.length > MAX_COVER) throw new BadRequestException('Cover photo too large');
  if (buf[0] !== 0xff || buf[1] !== 0xd8 || buf[2] !== 0xff) throw new BadRequestException('Cover must be a JPEG');
  mkdirSync(COVER_DIR, { recursive: true });
  const id = randomUUID();
  writeFileSync(join(COVER_DIR, id + '.jpg'), buf);
  return id;
}

@Controller()
export class BooksApi {
  /** Everything about one title. Admin and auditor. */
  @Get('books/:id/detail')
  async detail(@Headers('authorization') h: string, @Param('id') raw: string) {
    const a = await auth(h);
    if (!['super_admin', 'auditor'].includes(a.role)) throw new ForbiddenException();
    const id = uuid(raw);
    const book = (await pool.query(`SELECT b.id, b.sku, b.isbn, b.title, b.language, b.edition, b.active, b.cover_id, b.max_price_paise, b.offer_item, b.shop_featured, b.description, b.price_paise AS book_price_paise,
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
    return (await pool.query(`SELECT b.id, b.sku, b.isbn, b.title, b.language, b.active, b.cover_id, b.price_paise AS book_price_paise,
        ARRAY(SELECT code FROM book_barcodes WHERE book_id=b.id) AS barcodes,
        coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='godown'),0)::int AS godown_qty,
        coalesce((SELECT sum(s.quantity) FROM stock s JOIN locations l ON l.id=s.location_id WHERE s.book_id=b.id AND l.kind='stall'),0)::int AS stall_qty
      FROM books b WHERE NOT b.active ORDER BY b.title, b.language LIMIT 2000`)).rows;
  }

  /** Admin: set or replace a title's cover photo ({bookId, photo: base64 JPEG}); `photo: null` removes it. */
  @Post('books/cover')
  async setCover(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const bookId = uuid(b.bookId);
    const remove = b.photo === null;
    const body = { ...b, photo: undefined, photoLen: String(b.photo ?? '').length }; // keep the idempotency hash small
    return operation(a, body, 'bookCover', async (c, id) => {
      if (!(await c.query('SELECT 1 FROM books WHERE id=$1', [bookId])).rowCount) throw new NotFoundException('Unknown book');
      const coverId = remove ? null : saveCover(b.photo);
      await c.query('UPDATE books SET cover_id=$2 WHERE id=$1', [bookId, coverId]);
      return { id, coverId };
    });
  }

  /** A cover JPEG (any signed-in user: sellers may see covers later). */
  @Get('books/cover/:id')
  async cover(@Headers('authorization') h: string, @Param('id') raw: string, @Res() res: any) {
    await auth(h);
    const id = uuid(raw);
    const file = join(COVER_DIR, id + '.jpg');
    if (!existsSync(file)) throw new NotFoundException('Cover missing');
    res.setHeader('Content-Type', 'image/jpeg');
    res.setHeader('Cache-Control', 'private, max-age=604800');
    res.end(readFileSync(file));
  }

  /** Admin: maximum price ({maxPricePaise: paise or null to remove}) and whether the title is a default offer ({offerItem}). */
  @Post('books/offer-setup')
  async offerSetup(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const bookId = uuid(b.bookId);
    const max = b.maxPricePaise === undefined ? undefined : b.maxPricePaise === null ? null : priceOf(b.maxPricePaise);
    if (b.offerItem !== undefined && typeof b.offerItem !== 'boolean') throw new BadRequestException('offerItem must be true or false');
    return operation(a, b, 'bookOfferSetup', async (c, id) => {
      const cur = (await c.query(`SELECT b.max_price_paise, b.offer_item, coalesce((SELECT pp.price_paise FROM product_prices pp JOIN price_lists pl ON pl.id=pp.price_list_id
          WHERE pp.book_id=b.id AND pl.name='STANDARD' AND pl.active AND pp.effective_from<=${IST_TODAY} ORDER BY pp.effective_from DESC LIMIT 1), b.price_paise) AS price
        FROM books b WHERE b.id=$1 FOR UPDATE OF b`, [bookId])).rows[0];
      if (!cur) throw new NotFoundException('Unknown book');
      if (max && max <= cur.price) throw new BadRequestException(`Maximum price must be more than the minimum price ₹${(cur.price / 100).toFixed(2)}`);
      const r = (await c.query('UPDATE books SET max_price_paise=$2, offer_item=$3 WHERE id=$1 RETURNING max_price_paise, offer_item',
        [bookId, max === undefined ? cur.max_price_paise : max, b.offerItem ?? cur.offer_item])).rows[0];
      return { id, bookId, maxPricePaise: r.max_price_paise, offerItem: r.offer_item };
    });
  }

  /** New title with optional price (from today) and optional barcode, all or nothing. */
  @Post('books/create')
  async create(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    // The godown and the BBT admin meet new titles first; the selling price stays with the super admin.
    if (!['super_admin', 'bbt_admin', 'godown_manager'].includes(a.role)) throw new ForbiddenException();
    if (a.role !== 'super_admin' && b.pricePaise) throw new ForbiddenException('Only the super admin sets the selling price');
    const sku = str(b.sku, 64), title = str(b.title), language = str(b.language, 60);
    const isbn = b.isbn ? str(b.isbn, 32) : null;
    const price = b.pricePaise === undefined || b.pricePaise === null || b.pricePaise === 0 ? 0 : priceOf(b.pricePaise);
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

