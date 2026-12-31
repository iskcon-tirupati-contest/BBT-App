// The stall's own UPI QR picture for Offline payments: one per stall, set by the admin.
import { BadRequestException, Body, Controller, Get, Headers, NotFoundException, Param, Post, Res } from '@nestjs/common';
import { randomUUID } from 'node:crypto';
import { admin, auth, location, operation, pool, uuid } from './core';

const MAX_IMAGE = 1_500_000;

function jpeg(b64: any): Buffer {
  if (typeof b64 !== 'string' || b64.length < 100) throw new BadRequestException('QR picture required');
  const buf = Buffer.from(b64.replace(/^data:image\/jpeg;base64,/, ''), 'base64');
  if (buf.length > MAX_IMAGE) throw new BadRequestException('QR picture too large');
  if (buf[0] !== 0xff || buf[1] !== 0xd8 || buf[2] !== 0xff) throw new BadRequestException('QR picture must be a JPEG');
  return buf;
}

@Controller()
export class StallQrApi {
  /** Admin: set or replace the stall's QR picture ({locationId, photo: base64 JPEG}); `photo: null` takes it off. */
  @Post('locations/qr')
  async set(@Headers('authorization') h: string, @Body() b: any) {
    const a = await auth(h);
    admin(a);
    const loc = uuid(b.locationId), image = b.photo === null ? null : jpeg(b.photo);
    const body = { ...b, photo: undefined, photoLen: String(b.photo ?? '').length }; // keep the idempotency hash small
    return operation(a, body, 'stallQr', async (c, id) => {
      await location(c, loc, 'stall');
      await c.query('SELECT id FROM locations WHERE id=$1 FOR UPDATE', [loc]);
      // The picture goes on the stall's QR record, so sales waiting on a phone without network keep pointing to it.
      let qr = (await c.query(`SELECT id FROM payment_qr_codes WHERE location_id=$1 AND purpose='books' AND active_from<=now() AND (active_until IS NULL OR active_until>now())
        ORDER BY (image_id IS NOT NULL) DESC, active_from, id LIMIT 1`, [loc])).rows[0]?.id;
      if (!qr && image) {
        qr = randomUUID();
        await c.query("INSERT INTO payment_qr_codes(id,qr_identifier,location_id,purpose) VALUES($1,$2,$3,'books')", [qr, 'STALL-' + loc, loc]);
      }
      if (image) await c.query('INSERT INTO stall_qr_images(id,qr_code_id,image,created_by) VALUES($1,$2,$3,$4)', [id, qr, image, a.id]);
      if (qr) await c.query('UPDATE payment_qr_codes SET image_id=$2 WHERE id=$1', [qr, image ? id : null]);
      return { id, qrCodeId: qr ?? null, imageId: image ? id : null };
    });
  }

  @Get('locations/qr/:id')
  async image(@Headers('authorization') h: string, @Param('id') raw: string, @Res() res: any) {
    await auth(h);
    const row = (await pool.query('SELECT image FROM stall_qr_images WHERE id=$1', [uuid(raw)])).rows[0];
    if (!row) throw new NotFoundException('QR picture missing');
    res.setHeader('Content-Type', 'image/jpeg');
    res.setHeader('Cache-Control', 'private, max-age=604800');
    res.end(row.image);
  }
}
