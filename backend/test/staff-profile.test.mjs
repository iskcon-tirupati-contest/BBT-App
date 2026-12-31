// Staff profile, documents, the verify-and-lock switch and login by mobile + WhatsApp code.
import { test, before, after } from 'node:test';
import assert from 'node:assert/strict';
import http from 'node:http';
import { API, db, rid, get, post, ok, status, login, adminLogin } from './helpers.mjs';

const S = { sms: [], told: [], fail: false };
let sms;
before(() => new Promise(done => {
  sms = http.createServer((req, res) => {
    let body = '';
    req.on('data', d => (body += d)).on('end', () => {
      const m = JSON.parse(body).whatsapp.messages[0], [text, button] = m.content.template.components;
      if (!button) S.told.push({ to: m.to, template: m.content.template.name, text: text.parameters.map(p => p.text) });
      else S.sms.push({ same: text.parameters[0].text === button.parameters[0].text, to: m.to, otp: text.parameters[0].text, template: m.content.template.name, url: req.url, auth: req.headers.authorization });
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
  assert.deepEqual(S.sms.map(({ otp, ...x }) => x), [{ same: true, to: '+919848011111', template: 'bbt_login_code', url: '/v2/accounts/acc/messages', auth: 'Basic ' + Buffer.from('key:fake_token').toString('base64') }]);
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

test('login code: provider failure is told, no two people on one number, switched-off accounts get no code, 30 per hour', async () => {
  await oldCodes('9848022222');
  S.fail = true;
  await status(post('/auth/otp/send', { mobile: '9848022222' }), 503);
  S.fail = false;
  await assert.rejects(db.query("UPDATE staff_profiles SET mobile='+91 98480-22222' WHERE staff_id=$1", [S.id]), /staff_profiles_mobile_unique/);
  const n = S.sms.length;
  await ok(post('/staff/active', { requestId: rid(), staffId: S.otherId, active: false }, S.admin));
  for (let i = 0; i < 29; i++) { await oldCodes('9848022222'); await ok(post('/auth/otp/send', { mobile: '9848022222' })); }
  assert.equal(S.sms.length, n, 'switched-off account');
  await oldCodes('9848022222');
  assert.match((await status(post('/auth/otp/send', { mobile: '9848022222' }), 400)).message, /one hour/);
});

test('the admin needs the current password to change the login mobile', async () => {
  await status(post('/me/profile', { requestId: rid(), fullName: 'Test Admin', mobile: '9848099999' }, S.admin), 400);
  await ok(post('/me/profile', { requestId: rid(), fullName: 'Test Admin', mobile: '9848099999', currentPassword: 'TestAdminPass123!' }, S.admin));
  assert.equal(Number((await db.query("SELECT count(*) AS n FROM operation_requests WHERE response::text LIKE '%TestAdminPass%'")).rows[0].n), 0);
});

test('the admin changes their own password; other sessions end; staff do the same with theirs', async () => {
  const other = await adminLogin(), change = (currentPassword, newPassword, token = S.admin) => post('/me/profile', { requestId: rid(), currentPassword, newPassword }, token);
  await status(change('wrong-password', 'NewAdminPass1!'), 400);
  await status(change('TestAdminPass123!', 'short'), 400);
  // Staff change their own, also when their profile is locked; without the old one only right after a login by code.
  await status(change('wrong-password', 'NewStaffPass1!', S.one), 400);
  await status(change(undefined, 'NewStaffPass1!', S.one), 400);
  await ok(change('SpPass123456!', 'NewStaffPass1!', S.one));
  const mine = (await ok(get('/me', S.one))).id;
  await db.query("UPDATE sessions SET code_login_at=now()-interval '31 minutes' WHERE staff_id=$1", [mine]);
  await status(change(undefined, 'SpPass123456!', S.one), 400);
  await db.query('UPDATE sessions SET code_login_at=now() WHERE staff_id=$1', [mine]);
  await ok(change(undefined, 'SpPass123456!', S.one));
  await ok(change('TestAdminPass123!', 'NewAdminPass1!'));
  await ok(get('/me', S.admin));
  await status(get('/me', other), 401);
  await status(post('/auth/login', { username: 'test_admin', password: 'TestAdminPass123!' }), 401);
  await ok(change('NewAdminPass1!', 'TestAdminPass123!')); // back, for the test files after this one
});

test('one mobile per person: creating and editing refuse a number that is in use, also by an inactive account', async () => {
  const make = (username, mobile) => post('/staff', { username, password: 'SpPass123456!', role: 'seller', locationIds: [], fullName: username, mobile }, S.admin);
  assert.match((await status(make('sp_dup', '+91 98480 11111'), 409)).message, /already belongs to Sp One/);
  assert.match((await status(make('sp_dup', '9848022222'), 409)).message, /Sp Two \(inactive account\)/);
  await status(make('sp_dup', '12345'), 400);
  const id = (await ok(make('sp_dup', '0 98480 44444'))).id;
  assert.equal((await ok(get(`/staff/${id}/profile`, S.admin))).profile.mobile, '9848044444');
  await status(post('/staff/update', { requestId: rid(), staffId: id, fullName: 'sp_dup', mobile: '9848011111' }, S.admin), 409);
  await ok(post('/staff/update', { requestId: rid(), staffId: id, fullName: 'sp_dup', mobile: '9848044444' }, S.admin));
  const e = await status(post('/me/profile', { requestId: rid(), mobile: '9848044444' }, S.one), 409);
  assert.doesNotMatch(e.message, /sp_dup/, 'staff do not learn whose number it is');
});

// ---------- registration page and approvals ----------
const NUM = '9700011111';
const register = async mobile => {
  await oldCodes(mobile);
  await ok(post('/registration/code', { mobile }));
  return ok(post('/registration/verify', { mobile, code: S.sms.at(-1).otp }));
};
const FORM = { fullName: 'Ravi  Kumar', dateOfBirth: '1998-05-04', presentAddress: 'Tirupati', qualification: 'B.Com', password: 'RaviPass1234', consent: true, role: 'super_admin', dateOfJoining: '2001-01-01', mobile: '9999999999' };
const paper = (token, kind, file = JPEG) => post('/registration/document', { token, kind, file, name: kind + '.jpg' });

test('registration: number confirmed by code, papers and required details checked, then the admin is told', async () => {
  await status(post('/registration/code', { mobile: '123' }), 400);
  await ok(post('/registration/code', { mobile: NUM }));
  const otp = S.sms.at(-1).otp;
  await status(post('/auth/otp/verify', { mobile: NUM, code: otp }), 400); // never a login code
  await status(post('/registration/verify', { mobile: NUM, code: otp === '000000' ? '111111' : '000000' }), 400);
  const v = await ok(post('/registration/verify', { mobile: NUM, code: otp }));
  assert.equal(v.status, 'draft');
  S.reg = v.token;
  await status(paper('x', 'photo'), 401);
  await status(paper(S.reg, 'photo', PDF), 400);
  await status(post('/registration/submit', { token: S.reg, ...FORM, presentAddress: '' }), 400);
  assert.match((await status(post('/registration/submit', { token: S.reg, ...FORM }), 400)).message, /photo.*Aadhaar.*passbook/);
  await ok(paper(S.reg, 'photo'));
  S.photo = (await ok(paper(S.reg, 'photo'))).id;
  await ok(paper(S.reg, 'aadhaar', PDF));
  await ok(paper(S.reg, 'bank_passbook'));
  const extra = (await ok(paper(S.reg, 'certificate'))).id;
  await ok(post('/registration/document/remove', { token: S.reg, documentId: extra }));
  assert.deepEqual((await ok(post('/registration/state', { token: S.reg }))).documents.map(d => d.kind), ['aadhaar', 'bank_passbook', 'photo']);
  await status(post('/registration/submit', { token: S.reg, ...FORM, consent: false }), 400);
  await status(post('/registration/submit', { token: S.reg, ...FORM, password: 'short' }), 400);
  assert.equal((await ok(post('/registration/submit', { token: S.reg, ...FORM }))).status, 'pending');
  await status(paper(S.reg, 'resume'), 409);
  await status(post('/registration/submit', { token: S.reg, ...FORM }), 409);
  for (let i = 0; i < 20 && !S.told.length; i++) await new Promise(f => setTimeout(f, 50));
  assert.deepEqual(S.told, [{ to: '+919848099999', template: 'bbt_staff_new', text: ['Ravi Kumar', NUM] }]);
});

test('registration: only the admin sees it; approving makes a verified account and tells the person', async () => {
  await status(get('/registrations', S.one), 403);
  await status(get('/registrations/documents/' + S.photo, S.one), 403);
  await status(get('/registrations/documents/' + S.photo), 401);
  const list = await ok(get('/registrations', S.admin));
  assert.deepEqual(list.map(x => [x.mobile, x.photo_id]), [[NUM, S.photo]]);
  const id = list[0].id;
  await status(get('/registrations/' + id, S.one), 403);
  const d = await ok(get('/registrations/' + id, S.admin));
  assert.deepEqual([d.profile.mobile, d.profile.date_of_birth, d.profile.date_of_joining, d.suggestedUsername, d.documents.length], [NUM, '1998-05-04', '', 'ravi', 3]);
  assert.doesNotMatch(JSON.stringify(d), /password|token/i);
  await ok(get('/registrations/documents/' + S.photo, S.admin));

  const body = { registrationId: id, username: 'ravi', role: 'seller' };
  await status(post('/registrations/approve', { requestId: rid(), ...body }, S.one), 403);
  await status(post('/registrations/approve', { requestId: rid(), ...body, role: 'super_admin' }, S.admin), 400);
  assert.match((await status(post('/registrations/approve', { requestId: rid(), ...body, username: 'SP_one' }, S.admin), 409)).message, /already taken/);
  const req = { requestId: rid(), ...body };
  const r = await ok(post('/registrations/approve', req, S.admin));
  assert.equal(r.messageSent, true);
  assert.equal((await ok(post('/registrations/approve', req, S.admin))).staffId, r.staffId);
  assert.deepEqual(S.told.slice(1), [{ to: '+91' + NUM, template: 'bbt_staff_approved', text: ['Ravi Kumar', 'ravi'] }], 'told once');

  const t = await login('ravi', FORM.password), me = await ok(get('/me/profile', t));
  assert.deepEqual([me.verified, me.profile.role, me.profile.mobile, me.profile.qualification, me.profile.date_of_joining, me.profile.doc_aadhar, me.documents.length], [true, 'seller', NUM, 'B.Com', '', true, 3]);
  await ok(get('/staff/documents/' + S.photo, t));
  assert.deepEqual(await ok(get('/registrations', S.admin)), []);
  await status(post('/registration/state', { token: S.reg }), 401);
  assert.deepEqual(await register(NUM), { status: 'account' });
});

test('registration: declining deletes the papers, keeps the reason, and the person may try again', async () => {
  const m = '9700022222', v = await register(m);
  for (const k of ['photo', 'aadhaar', 'bank_passbook']) await ok(paper(v.token, k));
  await ok(post('/registration/submit', { token: v.token, ...FORM, fullName: 'Second Person' }));
  const g = (await ok(get('/registrations', S.admin)))[0];
  S.fail = true; // a WhatsApp failure must not stop the admin
  await status(post('/registrations/decline', { requestId: rid(), registrationId: g.id }, S.one), 403);
  await ok(post('/registrations/decline', { requestId: rid(), registrationId: g.id, reason: 'Photo is not clear' }, S.admin));
  S.fail = false;
  const row = (await db.query('SELECT details, password_hash FROM staff_registrations WHERE id=$1', [g.id])).rows[0];
  assert.deepEqual(row, { details: null, password_hash: null });
  await status(get('/registrations/documents/' + g.photo_id, S.admin), 404);
  const again = await register(m);
  assert.deepEqual([again.status, again.reason, again.documents.length], ['declined', 'Photo is not clear', 0]);
  for (const k of ['photo', 'aadhaar', 'bank_passbook']) await ok(paper(again.token, k));
  await ok(post('/registration/submit', { token: again.token, ...FORM, fullName: 'Second Person' }));
  const g2 = (await ok(get('/registrations', S.admin)))[0];
  S.fail = true;
  const r = await ok(post('/registrations/approve', { requestId: rid(), registrationId: g2.id, username: 'second.person', role: 'auditor' }, S.admin));
  S.fail = false;
  assert.equal(r.messageSent, false, 'account made, message failed');
  await login('second.person', FORM.password);
});

test('registration: unfinished forms are deleted after 2 days', async () => {
  const v = await register('9700033333');
  await ok(paper(v.token, 'photo'));
  await db.query("UPDATE staff_registrations SET updated_at=now()-interval '3 days' WHERE mobile='9700033333'");
  await ok(post('/registration/code', { mobile: '9700044444' }));
  assert.equal((await db.query("SELECT count(*)::int AS n FROM staff_registrations WHERE mobile='9700033333'")).rows[0].n, 0);
});
