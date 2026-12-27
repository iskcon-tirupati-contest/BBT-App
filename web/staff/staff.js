'use strict';
// Staff registration: confirm the mobile with a WhatsApp code, fill the form, add papers, send to the admin.
const $main = document.getElementById('main');
function h(tag, attrs, ...kids) {
  const n = document.createElement(tag);
  for (const [k, v] of Object.entries(attrs || {})) {
    if (v == null || v === false) continue;
    if (k.startsWith('on')) n.addEventListener(k.slice(2), v);
    else if (k === 'class') n.className = v;
    else if (k === 'value') n.value = v;
    else n.setAttribute(k, v === true ? '' : v);
  }
  for (const c of kids.flat(Infinity)) if (c != null && c !== false) n.append(c.nodeType ? c : String(c));
  return n;
}
const store = { get: k => { try { return sessionStorage.getItem('bbtReg.' + k); } catch { return null; } }, set: (k, v) => { try { v == null ? sessionStorage.removeItem('bbtReg.' + k) : sessionStorage.setItem('bbtReg.' + k, v); } catch { /* private window */ } } };
async function api(path, body) {
  let r;
  try { r = await fetch('/api/registration/' + path, { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify(body) }); }
  catch { throw new Error('No internet connection. Please try again'); }
  const d = await r.json().catch(() => ({}));
  if (!r.ok) {
    const e = new Error((Array.isArray(d.message) ? d.message.join(', ') : d.message) || 'Something went wrong. Please try again');
    e.status = r.status;
    throw e;
  }
  return d;
}
function show(...nodes) { $main.replaceChildren(...nodes); window.scrollTo(0, 0); }
const field = (label, input, cls) => h('label', { class: 'f' + (cls ? ' ' + cls : '') }, label, input);
const errLine = () => h('p', { class: 'err', role: 'alert' });

// ---------- step 1: the number ----------
function startScreen(message) {
  store.set('token', null);
  const mobile = h('input', { type: 'tel', inputmode: 'numeric', autocomplete: 'tel-national', maxlength: 16, required: true, value: store.get('mobile') || '' }), err = errLine(), go = h('button', { class: 'btn' }, 'Send code on WhatsApp');
  if (message) err.textContent = message;
  show(h('form', { class: 'card', novalidate: true, onsubmit: async e => {
    e.preventDefault();
    const m = mobile.value.replace(/\D/g, '').slice(-10);
    if (!/^[6-9]\d{9}$/.test(m)) { err.textContent = 'Enter your 10-digit mobile number'; mobile.focus(); return; }
    go.disabled = true; err.textContent = '';
    try { await api('code', { mobile: m }); store.set('mobile', m); codeScreen(m); } catch (x) { err.textContent = x.message; go.disabled = false; }
  } }, h('h2', null, 'Join our team'), h('p', { class: 'muted' }, 'First we confirm your mobile number. It must have WhatsApp: your approval message and login codes come there.'),
    field('Mobile number (WhatsApp)', mobile), err, h('div', { style: 'height:16px' }), go,
    h('p', { class: 'muted small', style: 'margin:16px 0 0' }, 'Keep ready: your photo, Aadhaar and bank passbook (photos or PDF). Filling the form takes about 10 minutes.')));
}
function codeScreen(mobile) {
  const code = h('input', { class: 'code', inputmode: 'numeric', autocomplete: 'one-time-code', maxlength: 6, 'aria-label': '6-digit code' }), err = errLine(), go = h('button', { class: 'btn' }, 'Confirm');
  const again = h('button', { type: 'button', class: 'link', disabled: true });
  let left = 30;
  const tick = () => { again.disabled = left > 0; again.textContent = left > 0 ? `Send again in ${left} s` : 'Send the code again'; if (left-- > 0) setTimeout(tick, 1000); };
  again.addEventListener('click', async () => { again.disabled = true; err.textContent = ''; try { await api('code', { mobile }); left = 30; tick(); } catch (x) { err.textContent = x.message; again.disabled = false; } });
  let busy = false;
  const send = async () => {
    if (busy) return;
    if (!/^\d{6}$/.test(code.value)) { err.textContent = 'Enter the 6-digit code'; code.focus(); return; }
    busy = go.disabled = true; err.textContent = '';
    try { const d = await api('verify', { mobile, code: code.value }); if (d.token) store.set('token', d.token); route({ ...d, mobile }); }
    catch (x) { err.textContent = x.message; code.value = ''; code.focus(); busy = go.disabled = false; }
  };
  code.addEventListener('input', () => { code.value = code.value.replace(/\D/g, '').slice(0, 6); if (code.value.length === 6) send(); });
  show(h('form', { class: 'card center', novalidate: true, onsubmit: e => { e.preventDefault(); send(); } },
    h('h2', null, 'Enter the code'), h('p', { class: 'muted' }, `We sent a 6-digit code on WhatsApp to ${mobile}.`), field('', code), err, h('div', { style: 'height:16px' }), go,
    h('div', null, again, ' ', h('button', { type: 'button', class: 'link', onclick: () => startScreen() }, 'Change number'))));
  code.focus(); tick();
}
function route(d) {
  if (d.status === 'account') return doneScreen('This number already has an account', 'Open the BBT Tirupati app, choose Mobile number and log in with a WhatsApp code. If you cannot log in, please contact the office.');
  if (d.status === 'pending') return doneScreen('Your form is with the admin', 'We are checking your details. You will get a WhatsApp message when you are approved.');
  formScreen(d);
}
function doneScreen(title, text) {
  show(h('section', { class: 'card center' }, h('div', { class: 'tick', 'aria-hidden': 'true' }, '✓'), h('h2', null, title), h('p', { class: 'muted' }, text)));
}

// ---------- step 2: the form ----------
const BLOOD = ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-'], MARITAL = ['Single', 'Married', 'Widowed', 'Divorced', 'Separated'];
const DOCS = [['aadhaar', 'Aadhaar', 'Front and back in one photo or PDF', true], ['bank_passbook', 'Bank passbook', 'First page, for your salary', true], ['resume', 'Resume'], ['certificate', 'Education certificates', 'You can add more than one'], ['experience', 'Experience letters', 'You can add more than one'], ['reference_aadhaar', 'Aadhaar of your reference'], ['other', 'Other papers', 'You can add more than one']];
const MANY = new Set(['certificate', 'experience', 'other']);
const readUrl = f => new Promise((ok, no) => { const r = new FileReader(); r.onload = () => ok(r.result); r.onerror = () => no(new Error('Could not read this file')); r.readAsDataURL(f); });
/** A picture made smaller, or the PDF as it is. */
async function toUpload(f, max) {
  if (f.type === 'application/pdf') { if (f.size > 2e6) throw new Error('This PDF is too large (2 MB at most)'); return readUrl(f); }
  let img;
  try { img = await createImageBitmap(f); } catch { throw new Error('This file cannot be used. Choose a JPG or PNG photo, or a PDF'); }
  for (const [side, q] of [[max, 0.85], [max * 0.7, 0.75], [max * 0.5, 0.7]]) {
    const k = Math.min(1, side / Math.max(img.width, img.height)), c = document.createElement('canvas');
    c.width = Math.round(img.width * k); c.height = Math.round(img.height * k);
    const x = c.getContext('2d');
    x.fillStyle = '#fff'; x.fillRect(0, 0, c.width, c.height); x.drawImage(img, 0, 0, c.width, c.height);
    const url = c.toDataURL('image/jpeg', q);
    if (url.length < 2.5e6) return url;
  }
  throw new Error('This photo is too large');
}
const today = () => new Date(Date.now() + 19800000).toISOString().slice(0, 10);

function formScreen(d) {
  const token = store.get('token'), files = d.documents || [], inputs = {}, wraps = {}, old = (() => { try { return JSON.parse(store.get('draft') || '{}'); } catch { return {}; } })();
  let uploads = 0;
  const lost = e => { if (e.status === 401) { startScreen('Please confirm your number again. What you typed is still here.'); return true; } return false; };
  function make(key, label, attrs = {}, opts = {}) {
    let el;
    if (opts.list) el = h('select', null, h('option', { value: '' }, 'Choose'), opts.list.map(v => h('option', { value: v }, v)));
    else if (opts.area) el = h('textarea', { rows: 3, maxlength: 1000 });
    else el = h('input', { type: 'text', maxlength: 120, ...attrs });
    if (key !== 'password' && old[key]) el.value = old[key];
    inputs[key] = el;
    return (wraps[key] = field(label + (opts.need ? ' *' : ''), el, opts.wide ? 'wide' : ''));
  }
  const num = (max, more) => ({ type: 'number', inputmode: 'decimal', min: 0, max, step: 'any', ...more });
  const saveDraft = () => store.set('draft', JSON.stringify(Object.fromEntries([...Object.entries(inputs).filter(([k]) => k !== 'password').map(([k, e]) => [k, e.value]), ['twoWheeler', wheels.checked]])));

  // photo
  const photoErr = errLine(), photoFile = h('input', { type: 'file', accept: 'image/*', hidden: true }), photoBtn = h('button', { type: 'button', class: 'photo', 'aria-label': 'Add your photo', onclick: () => photoFile.click() });
  const has = k => files.some(f => f.kind === k);
  const photoFace = src => photoBtn.replaceChildren(src ? h('img', { src, alt: 'Your photo' }) : h('span', null, has('photo') ? 'Photo added ✓' : 'Tap to add your photo *'));
  photoFace();
  async function send(kind, file, max) {
    uploads++;
    try {
      const data = await toUpload(file, max), r = await api('document', { token, kind, name: file.name, file: data });
      if (!MANY.has(kind)) for (let i = files.length - 1; i >= 0; i--) if (files[i].kind === kind) files.splice(i, 1);
      files.push(r);
      return data;
    } finally { uploads--; }
  }
  photoFile.addEventListener('change', async () => {
    const f = photoFile.files[0]; photoFile.value = '';
    if (!f) return;
    photoErr.textContent = ''; photoBtn.disabled = true; photoBtn.replaceChildren(h('span', null, 'Uploading…'));
    try { photoFace(await send('photo', f, 1000)); } catch (x) { if (!lost(x)) { photoErr.textContent = x.message; photoFace(); } }
    photoBtn.disabled = false;
  });

  // papers
  const docRows = {};
  const docRow = ([kind, label, hint, need]) => {
    const list = h('ul', { class: 'files' }), err = errLine(), file = h('input', { type: 'file', accept: 'image/*,application/pdf', hidden: true }), pick = h('button', { type: 'button', class: 'pick', onclick: () => file.click() });
    const draw = () => {
      const mine = files.filter(f => f.kind === kind);
      list.replaceChildren(...mine.map(f => h('li', null, '✓ ' + (f.file_name || 'Added'), h('button', { type: 'button', class: 'link red', onclick: async e => {
        e.target.disabled = true; err.textContent = '';
        try { await api('document/remove', { token, documentId: f.id }); files.splice(files.indexOf(f), 1); draw(); } catch (x) { if (!lost(x)) { err.textContent = x.message; e.target.disabled = false; } }
      } }, 'Remove'))));
      pick.textContent = !mine.length ? 'Add' : MANY.has(kind) ? 'Add more' : 'Change';
      pick.setAttribute('aria-label', pick.textContent + ' ' + label);
    };
    file.addEventListener('change', async () => {
      const f = file.files[0]; file.value = '';
      if (!f) return;
      err.textContent = ''; pick.disabled = true; pick.textContent = 'Uploading…';
      try { await send(kind, f, 1800); } catch (x) { if (lost(x)) return; err.textContent = x.message; }
      pick.disabled = false; draw();
    });
    draw();
    const row = h('div', { class: 'doc' }, h('div', null, h('b', null, label + (need ? ' *' : '')), h('small', null, hint || 'If you have it')), pick, file, list, err);
    docRows[kind] = { row, err };
    return row;
  };

  const wheels = h('input', { type: 'checkbox' }); wheels.checked = !!old.twoWheeler;
  const consent = h('input', { type: 'checkbox' }), seePw = h('input', { type: 'checkbox', onchange: e => { inputs.password.type = e.target.checked ? 'text' : 'password'; } });
  const err = errLine(), go = h('button', { class: 'btn' }, 'Send to the admin');
  const ref = n => h('div', { class: 'ref' }, h('b', null, 'Person ' + n), h('div', { class: 'grid' }, make(`ref${n}.name`, 'Name'), make(`ref${n}.relation`, 'Relation to you', { maxlength: 80 }), make(`ref${n}.mobile`, 'Mobile', { type: 'tel', inputmode: 'numeric', maxlength: 16 }), make(`ref${n}.profession`, 'Work'), make(`ref${n}.address`, 'Address', { maxlength: 500 }, { wide: true })));

  const form = h('form', { novalidate: true, oninput: saveDraft, onsubmit: async e => {
    e.preventDefault();
    for (const w of Object.values(wraps)) w.classList.remove('bad');
    err.textContent = photoErr.textContent = '';
    const v = Object.fromEntries(Object.entries(inputs).map(([k, el]) => [k, k === 'password' ? el.value : el.value.trim()]));
    const phone = s => /^[6-9]\d{9}$/.test(s.replace(/\D/g, '').slice(-10));
    const fail = (key, msg) => { err.textContent = msg; const w = wraps[key]; const d1 = w?.closest('details'); if (d1) d1.open = true; w?.classList.add('bad'); (w || docRows[key]?.row || (key === 'photo' ? photoBtn : go)).scrollIntoView({ block: 'center', behavior: 'smooth' }); inputs[key]?.focus({ preventScroll: true }); if (key === 'photo') photoErr.textContent = msg; if (docRows[key]) docRows[key].err.textContent = msg; };
    if (uploads) return fail('', 'Please wait, a file is still uploading');
    if (!has('photo')) return fail('photo', 'Please add your photo');
    if (v.fullName.length < 3) return fail('fullName', 'Enter your full name');
    if (!v.dateOfBirth || v.dateOfBirth >= today() || v.dateOfBirth < '1920-01-01') return fail('dateOfBirth', 'Enter your date of birth');
    if (!v.presentAddress) return fail('presentAddress', 'Enter your address');
    if (v.altMobile && !phone(v.altMobile)) return fail('altMobile', 'The other mobile needs 10 digits');
    if (v.dependentsCount && !(/^\d+$/.test(v.dependentsCount) && +v.dependentsCount <= 50)) return fail('dependentsCount', 'Dependents: enter a number');
    if (v.yearOfPassing && !(+v.yearOfPassing >= 1950 && +v.yearOfPassing <= 2100 && /^\d{4}$/.test(v.yearOfPassing))) return fail('yearOfPassing', 'Year of passing: 4 digits, like 2019');
    if (v.percentage && !(+v.percentage >= 0 && +v.percentage <= 100)) return fail('percentage', 'Percentage: 0 to 100');
    for (const [k, l, , need] of DOCS) if (need && !has(k)) return fail(k, 'Please add your ' + l);
    if (v.password.length < 8 || v.password.trim() !== v.password) return fail('password', 'Password: at least 8 characters, no space at the start or end');
    if (!consent.checked) return fail('', 'Please tick the box to agree');
    const body = { token, consent: true, password: v.password, twoWheeler: wheels.checked, references: [1, 2].map(n => Object.fromEntries(['name', 'relation', 'mobile', 'profession', 'address'].map(k => [k, v[`ref${n}.${k}`]]))).filter(r => Object.values(r).some(Boolean)) };
    for (const [k, x] of Object.entries(v)) if (!k.startsWith('ref') && k !== 'password' && x) body[k] = x;
    go.disabled = true; go.textContent = 'Sending…';
    try { await api('submit', body); store.set('draft', null); doneScreen('Thank you! Your form is sent', 'The admin will check your details. You will get a WhatsApp message when you are approved. Then open the BBT Tirupati app, choose Mobile number and log in with a WhatsApp code.'); }
    catch (x) { if (!lost(x)) { err.textContent = x.message; go.disabled = false; go.textContent = 'Send to the admin'; } }
  } },
    d.status === 'declined' ? h('div', { class: 'note' }, h('b', null, 'Your last form was not approved. '), d.reason || 'Please contact the office for details.', ' You can fill it again and send it.') : null,
    h('section', { class: 'card' }, photoBtn, photoFile, h('div', { class: 'center' }, photoErr),
      h('h2', { style: 'margin-top:14px' }, 'About you'), h('p', { class: 'muted small' }, 'Fields with * are needed. Everything else can stay empty.'),
      h('div', { class: 'grid' }, make('fullName', 'Full name, as in Aadhaar', { autocomplete: 'name' }, { need: true }), field('Mobile (confirmed)', h('input', { value: d.mobile, disabled: true })),
        make('dateOfBirth', 'Date of birth', { type: 'date', max: today(), min: '1920-01-01' }, { need: true }), make('altMobile', 'Other mobile', { type: 'tel', inputmode: 'numeric', maxlength: 16 }),
        make('presentAddress', 'Address', {}, { area: true, need: true, wide: true }), make('bloodGroup', 'Blood group', {}, { list: BLOOD }), make('maritalStatus', 'Marital status', {}, { list: MARITAL }),
        make('dependentsCount', 'Family members who depend on you', num(50, { inputmode: 'numeric' }))),
      h('label', { class: 'chk', style: 'margin-top:12px' }, wheels, 'I have a two-wheeler')),
    h('section', { class: 'card' }, h('details', { open: true }, h('summary', null, 'Education'), h('div', { class: 'grid' }, make('qualification', 'Highest qualification'), make('specialization', 'Subject'), make('university', 'School, college or university', { maxlength: 200 }), make('yearOfPassing', 'Year of passing', num(2100, { inputmode: 'numeric' })), make('grade', 'Grade', { maxlength: 40 }), make('percentage', 'Percentage', num(100))))),
    h('section', { class: 'card' }, h('details', { open: true }, h('summary', null, 'Previous work'), h('div', { class: 'grid' }, make('previousCompany', 'Last company', { maxlength: 200 }), make('previousDesignation', 'Your job there'), make('workExperience', 'Total experience', { maxlength: 200, placeholder: 'like 2 years' }), make('dateOfResign', 'Date you left', { type: 'date', max: today() })))),
    h('section', { class: 'card' }, h('details', { open: true }, h('summary', null, 'References'), h('p', { class: 'muted small', style: 'margin:4px 0 0' }, 'People who know you and whom we can call.'), ref(1), ref(2))),
    h('section', { class: 'card' }, h('h2', null, 'Papers'), h('p', { class: 'muted small' }, 'Take a clear photo or choose a PDF (2 MB at most). Only the admin can see them.'), DOCS.map(docRow)),
    h('section', { class: 'card' }, h('h2', null, 'Your app password'), h('p', { class: 'muted small' }, 'After approval you can log in with your username (the admin tells you) and this password, or with your mobile number and a WhatsApp code.'),
      make('password', 'Password, 8 or more characters', { type: 'password', autocomplete: 'new-password', maxlength: 256 }, { need: true }), h('label', { class: 'chk' }, seePw, 'Show password'),
      h('label', { class: 'chk', style: 'margin:10px 0 14px' }, consent, h('span', null, 'My details are correct. I agree that BBT Tirupati stores them and my papers to check my registration and, if I join, for my employment, as written in the ', h('a', { href: 'https://api.krishnacontest.org/privacy', target: '_blank', rel: 'noopener' }, 'privacy policy'), '. *')),
      err, h('div', { style: 'height:10px' }), go));
  show(form);
}

(async () => {
  const token = store.get('token');
  if (!token) return startScreen();
  try { route(await api('state', { token })); } catch (e) { startScreen(e.status === 401 ? '' : e.message); }
})();
