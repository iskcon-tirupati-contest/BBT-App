// Staff profile, documents, the verify-and-lock switch and login by mobile + WhatsApp code.
import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { API, db, rid, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = { sms: [], fail: false };
let sms;
before(() => new Promise(done => {
  sms = http.createServer((req, res) => {
    let body = '';
    req.on('data', d => (body += d)).on('end', () => {
      const m = JSON.parse(body).whatsapp.messages[0], [text, button] = m.content.template.components;
      assert.equal(text.parameters[0].text, button.parameters[0].text);
      S.sms.push({ to: m.to, otp: text.parameters[0].text, template: m.content.template.name, url: req.url, auth: req.headers.authorization });
      res.statusCode = 202; // Exotel accepts the request even when it refuses the message
      res.end(JSON.stringify({ response: { whatsapp: { messages: [S.fail ? { code: 400, status: 'failed', error_data: { code: 1, message: 'no balance' } } : { code: 202, status: 'success', error_data: null }] } } }));
    });
  }).listen(Number(process.env.SMS_PORT), '127.0.0.1', done);
}));
after(() => new Promise(done => { sms.closeAllConnections?.(); sms.close(done); }));

const JPEG = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(400, 7)]).toString('base64');
const PDF = Buffer.from('%PDF-1.4\n' + 'x'.repeat(400)).toString('base64');
const upload = (token, kind, file, extra = {}) => post('/staff/documents', { requestId: rid(), kind, file, ...extra }, token);
const oldCodes = m => db.query("UPDATE login_codes SET created_at=created_at - interval '40 seconds' WHERE mobile=$1", [m]);

test('create staff with only the required fields; duplicate username says so', async () => {
  S.admin = await adminLogin();
  S.id = (await ok(post('/staff', { username: 'sp_one', password: 'SpPass123456!', role: 'seller', locationIds: [], fullName: 'Sp One', mobile: '+91 98480 11111', employeeCode: '', dependentsCount: null }, S.admin))).id;
  S.otherId = (await ok(post('/staff', { username: 'sp_two', password: 'SpPass123456!', role: 'seller', locationIds: [], fullName: 'Sp Two', mobile: '9848022222' }, S.admin))).id;
  const e = await status(post('/staff', { username: 'SP_one', password: 'SpPass123456!', role: 'seller', locationIds: [] }, S.admin), 409);
  assert.match(e.message, /already taken/);
  S.one = await login('sp_one', 'SpPass123456!');
  S.two = await login('sp_two', 'SpPass123456!');
});

test('dates come back as YYYY-MM-DD, so the same form can be saved again', async () => {
  const body = { staffId: S.id, fullName: 'Sp One', mobile: '+91 98480 11111', dateOfBirth: '1999-01-15', dateOfJoining: '2026-12-01', bloodGroup: 'Bombay (hh) positive' };
  await ok(post('/staff/update', { requestId: rid(), ...body }, S.admin));
  const row = (await ok(get('/staff', S.admin))).find(x => x.id === S.id);
  assert.deepEqual([row.date_of_birth, row.date_of_joining, row.blood_group], ['1999-01-15', '2026-12-01', 'Bombay (hh) positive']);
  await ok(post('/staff/update', { requestId: rid(), ...body, dateOfBirth: row.date_of_birth }, S.admin));
  assert.equal((await ok(get(`/staff/${S.id}/history`, S.admin))).staff.dateOfJoining, '2026-12-01');
});

test('staff edit their own profile; only sent fields change; admin-only fields are ignored', async () => {
  await ok(post('/me/profile', { requestId: rid(), presentAddress: 'Tirupati', dependentsCount: 2, role: 'super_admin', employeeCode: 'HACK', dateOfJoining: '2001-01-01', references: [{ name: 'Father', mobile: '9000000000' }, {}, {}] }, S.one));
  const p = (await ok(get('/me/profile', S.one))).profile;
  assert.deepEqual([p.present_address, p.dependents_count, p.full_name, p.date_of_birth, p.role, p.employee_code, p.date_of_joining], ['Tirupati', 2, 'Sp One', '1999-01-15', 'seller', null, '2026-12-01']);
  assert.equal(p.references.length, 1);
  await status(post('/me/profile', { requestId: rid(), mobile: '12345' }, S.one), 400);
  await status(post('/me/profile', { requestId: rid(), mobile: '98480 22222' }, S.one), 409);
  await status(post('/me/profile', { requestId: rid(), fullName: '' }, S.one), 400);
});

test('documents: photos and PDF only, one per kind, private to the person and the admin', async () => {
  const first = (await ok(upload(S.one, 'aadhaar', JPEG, { name: 'card.jpg' }))).documentId;
  S.doc = (await ok(upload(S.one, 'aadhaar', PDF, { name: 'card.pdf' }))).documentId;
  await status(get('/staff/documents/' + first, S.one), 404);
  S.cert = (await ok(upload(S.one, 'certificate', JPEG))).documentId;
  await ok(upload(S.one, 'certificate', PDF));
  await status(upload(S.one, 'resume', Buffer.from('<html>' + 'x'.repeat(200)).toString('base64')), 400);
  await status(upload(S.one, 'photo', PDF), 400);
  await status(upload(S.one, 'passport', JPEG), 400);
  await status(upload(S.one, 'photo', JPEG, { staffId: S.otherId }), 403);
  const mine = await ok(get('/me/profile', S.one));
  assert.deepEqual(mine.documents.map(d => d.kind), ['aadhaar', 'certificate', 'certificate']);
  assert.equal(mine.profile.doc_aadhar, true);
  const res = await fetch(`${API}/staff/documents/${S.doc}`, { headers: { authorization: `Bearer ${S.one}` } });
  assert.equal(res.headers.get('content-type'), 'application/pdf');
  assert.equal(Buffer.from(await res.arrayBuffer()).toString('base64'), PDF);
  await ok(get('/staff/documents/' + S.doc, S.admin));
  await status(get('/staff/documents/' + S.doc, S.two), 403);
  await status(get('/staff/documents/' + S.doc), 401);
  await status(get(`/staff/${S.id}/profile`, S.two), 403);
  await status(post('/staff/documents/remove', { requestId: rid(), documentId: S.doc }, S.two), 404);
});

test('verified and locked: sensitive details and documents cannot change until the admin unlocks', async () => {
  await status(post('/staff/verify', { requestId: rid(), staffId: S.id, verified: true }, S.one), 403);
  await ok(post('/staff/verify', { requestId: rid(), staffId: S.id, verified: true }, S.admin));
  const p = await ok(get('/me/profile', S.one));
  assert.equal(p.verified, true);
  for (const change of [{ fullName: 'Someone Else' }, { mobile: '9848033333' }, { dateOfBirth: '1990-01-01' }, { qualification: 'PhD' }, { workExperience: '9 years' }, { references: [] }])
    await status(post('/me/profile', { requestId: rid(), ...change }, S.one), 409);
  await ok(post('/me/profile', { requestId: rid(), fullName: 'Sp One', presentAddress: 'Renigunta', maritalStatus: 'Married' }, S.one)); // same name is not a change
  await status(upload(S.one, 'certificate', JPEG), 409);
  await status(upload(S.admin, 'certificate', JPEG, { staffId: S.id }), 409);
  await status(post('/staff/documents/remove', { requestId: rid(), documentId: S.cert }, S.one), 409);
  await ok(post('/staff/update', { requestId: rid(), staffId: S.id, fullName: 'Sp One', mobile: '9848011111', dateOfBirth: '1999-01-15' }, S.admin));
  assert.equal((await ok(get('/me/profile', S.one))).profile.doc_aadhar, true, 'admin save keeps the document tick');

  await ok(post('/staff/verify', { requestId: rid(), staffId: S.id, verified: false }, S.admin));
  await ok(post('/me/profile', { requestId: rid(), qualification: 'B.Com' }, S.one));
  await ok(post('/staff/documents/remove', { requestId: rid(), documentId: S.cert }, S.one));
  assert.equal((await ok(get('/me/profile', S.one))).documents.length, 2);
});

test('login by mobile and WhatsApp code: right code once, wrong codes limited, unknown numbers not revealed', async () => {
  assert.equal((await ok(get('/auth/options'))).otp, true);
  const r = await ok(post('/auth/otp/send', { mobile: '098480 11111' }));
  assert.deepEqual(S.sms.map(({ otp, ...x }) => x), [{ to: '+919848011111', template: 'bbt_login_code', url: '/v2/accounts/acc/messages', auth: 'Basic ' + Buffer.from('key:fake_token').toString('base64') }]);
  await status(post('/auth/otp/send', { mobile: '9848011111' }), 400); // too soon
  const wrong = S.sms[0].otp === '000000' ? '111111' : '000000';
  assert.match((await status(post('/auth/otp/verify', { mobile: '9848011111', code: wrong }), 400)).message, /4 tries left/);
  const s = await ok(post('/auth/otp/verify', { mobile: '9848011111', code: S.sms[0].otp }));
  assert.equal(s.username, 'sp_one');
  await ok(get('/me', s.token));
  await status(post('/auth/otp/verify', { mobile: '9848011111', code: S.sms[0].otp }), 400);

  const unknown = await ok(post('/auth/otp/send', { mobile: '9700000001' }));
  assert.equal(unknown.message, r.message);
  assert.equal(S.sms.length, 1);

  await ok(post('/auth/otp/send', { mobile: '9848022222' }));
  const code = S.sms[1].otp, bad = code === '000000' ? '111111' : '000000';
  for (let i = 0; i < 5; i++) await status(post('/auth/otp/verify', { mobile: '9848022222', code: bad }), 400);
  await status(post('/auth/otp/verify', { mobile: '9848022222', code }), 400); // used up, even the right one
});

test('login code: provider failure is told, shared or switched-off numbers get no code, 5 per hour', async () => {
  await oldCodes('9848022222');
  S.fail = true;
  await status(post('/auth/otp/send', { mobile: '9848022222' }), 503);
  S.fail = false;
  await db.query("UPDATE staff_profiles SET mobile='9848022222' WHERE staff_id=$1", [S.id]);
  let n = S.sms.length;
  await oldCodes('9848022222');
  await ok(post('/auth/otp/send', { mobile: '9848022222' }));
  assert.equal(S.sms.length, n, 'two people on one number');
  await db.query("UPDATE staff_profiles SET mobile='9848011111' WHERE staff_id=$1", [S.id]);
  await ok(post('/staff/active', { requestId: rid(), staffId: S.otherId, active: false }, S.admin));
  for (let i = 0; i < 3; i++) { await oldCodes('9848022222'); await ok(post('/auth/otp/send', { mobile: '9848022222' })); }
  assert.equal(S.sms.length, n, 'switched-off account');
  await oldCodes('9848022222');
  assert.match((await status(post('/auth/otp/send', { mobile: '9848022222' }), 400)).message, /one hour/);
});

test('the admin needs the current password to change the login mobile', async () => {
  await status(post('/me/profile', { requestId: rid(), fullName: 'Test Admin', mobile: '9848099999' }, S.admin), 400);
  await ok(post('/me/profile', { requestId: rid(), fullName: 'Test Admin', mobile: '9848099999', currentPassword: 'TestAdminPass123!' }, S.admin));
  assert.equal(Number((await db.query("SELECT count(*) AS n FROM operation_requests WHERE response::text LIKE '%TestAdminPass%'")).rows[0].n), 0);
});

test('the admin changes their own password; other sessions end; staff cannot use this', async () => {
  const other = await adminLogin(), change = (currentPassword, newPassword, token = S.admin) => post('/me/profile', { requestId: rid(), currentPassword, newPassword }, token);
  await status(change('wrong-password', 'NewAdminPass1!'), 400);
  await status(change('TestAdminPass123!', 'short'), 400);
  await status(change('SpPass123456!', 'NewStaffPass1!', S.one), 403);
  await ok(change('TestAdminPass123!', 'NewAdminPass1!'));
  await ok(get('/me', S.admin));
  await status(get('/me', other), 401);
  await status(post('/auth/login', { username: 'test_admin', password: 'TestAdminPass123!' }), 401);
  await ok(change('NewAdminPass1!', 'TestAdminPass123!')); // back, for the test files after this one
});
