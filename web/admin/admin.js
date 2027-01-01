'use strict';
// BBT Tirupati admin console (brihatmridangavidyalaya.com/admin). Same API and the same admin features as the Android app:
// The Android admin is the reference: same tabs, same names, same functions. This file has the helpers, Home, Reports,
// Books, Inventory, Online, Staff, Payroll and Stalls; work.js has Allocate, notifications and My profile; purchases.js has Purchases.

// ===================== helpers =====================
const $ = id => document.getElementById(id);
function h(tag, attrs, ...kids) {
  const n = document.createElement(tag);
  if (attrs) for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === 'class') n.className = v;
    else if (k.startsWith('on') && typeof v === 'function') n.addEventListener(k.slice(2), v);
    else if (k === 'value') n.value = v;
    else if (k === 'html') n.innerHTML = v; // only for static icon markup written in this file, never for data
    else n.setAttribute(k, v === true ? '' : v);
  }
  for (const c of kids.flat(Infinity)) if (c != null && c !== false) n.append(c.nodeType ? c : String(c));
  return n;
}
const rs = p => (p == null || p === '' ? '—' : '₹' + (Number(p) / 100).toLocaleString('en-IN', { maximumFractionDigits: 2 }));
const toPaise = (v, allowZero) => { const n = Number(String(v).replace(/[₹,\s]/g, '')); if (!Number.isFinite(n) || n < 0 || (!allowZero && n === 0)) throw new Error('Enter an amount in rupees'); return Math.round(n * 100); };
const istDay = (off = 0) => new Date(Date.now() + 19800000 + off * 864e5).toISOString().slice(0, 10);
const istMonth = () => istDay().slice(0, 7);
const fmt = d => (d ? new Date(d).toLocaleString('en-IN', { day: 'numeric', month: 'short', hour: 'numeric', minute: '2-digit' }) : '—');
const fmtDay = d => (d ? new Date(String(d).slice(0, 10) + 'T00:00:00').toLocaleDateString('en-IN', { day: 'numeric', month: 'short', year: 'numeric' }) : '—');
const time = d => (d ? new Date(d).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' }) : '—');
const n0 = v => Number(v || 0).toLocaleString('en-IN');
const uuid = () => (crypto.randomUUID ? crypto.randomUUID() : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => { const r = (Math.random() * 16) | 0; return (c === 'x' ? r : (r & 3) | 8).toString(16); }));
const ROLES = { super_admin: 'Super admin', godown_manager: 'Godown manager', stall_manager: 'Stall in-charge', allocation_manager: 'Stall manager', seller: 'Seller', auditor: 'Auditor', bbt_admin: 'BBT admin' };

let toastT;
function toast(msg, bad) { const t = $('toast'); t.textContent = msg; t.className = 'toast show' + (bad ? ' bad' : ''); clearTimeout(toastT); toastT = setTimeout(() => (t.className = 'toast'), 3500); }

// ===================== session + API =====================
const S = { token: sessionStorage.getItem('bbtAdminToken') || '', me: null };
async function api(path, body, opts = {}) {
  const r = await fetch('/api/' + path, { method: body === undefined ? 'GET' : 'POST', headers: { 'content-type': 'application/json', ...(S.token ? { authorization: 'Bearer ' + S.token } : {}) }, body: body === undefined ? undefined : JSON.stringify(body) });
  if (r.status === 401 && path !== 'auth/login') { signOut(true); throw new Error('Session expired; please sign in again'); }
  if (opts.blob) { if (!r.ok) throw new Error('Could not load image'); return r.blob(); }
  const data = await r.json().catch(() => ({}));
  if (!r.ok) throw new Error(Array.isArray(data.message) ? data.message.join(', ') : data.message || `Request failed (${r.status})`);
  return data;
}
const mutate = (path, body = {}) => api(path, { ...body, requestId: uuid() });
const isAdmin = () => S.me?.role === 'super_admin';

/** Runs an async action from a button: disables it, shows errors as a toast, returns the result. */
async function run(btn, fn, okMsg) {
  if (btn) btn.disabled = true;
  try { const r = await fn(); if (okMsg) toast(typeof okMsg === 'function' ? okMsg(r) : okMsg); return r; }
  catch (e) { toast(e.message, true); return undefined; }
  finally { if (btn) btn.disabled = false; }
}

// ===================== cached reference data =====================
const cache = {};
async function cached(key, path, ttl = 60000) {
  const c = cache[key];
  if (c && Date.now() - c.at < ttl) return c.data;
  const data = await api(path);
  cache[key] = { at: Date.now(), data };
  return data;
}
const forget = (...keys) => keys.forEach(k => delete cache[k]);
const locations = () => cached('locations', 'locations');
const books = () => cached('books', 'books', 120000);
const staffList = () => cached('staff', 'staff');
const locName = (list, id) => list.find(l => l.id === id)?.name || '—';

// ===================== UI building blocks =====================
function table(rows, cols, opts = {}) {
  if (!rows.length) return h('div', { class: 'tbl' }, h('div', { class: 'empty' }, opts.empty || 'Nothing here yet'));
  return h('div', { class: 'tbl' }, h('table', null,
    h('thead', null, h('tr', null, cols.map(c => h('th', { class: c[2] || null }, c[0])))),
    h('tbody', null, rows.map(r => h('tr', { class: opts.onRow ? 'click' : null, onclick: opts.onRow ? () => opts.onRow(r) : null },
      cols.map(c => { const v = c[1](r); return h('td', { class: c[2] || null }, v == null || v === '' ? '—' : v); }))))));
}
const kpi = (label, value, sub, cls, onclick) => h('div', { class: 'kpi' + (cls ? ' ' + cls : '') + (onclick ? ' click' : ''), onclick }, h('span', null, label), h('b', null, value), sub ? h('small', null, sub) : null);
const panel = (title, ...kids) => h('section', { class: 'panel' }, title ? h('h2', null, title) : null, ...kids);
const field = (label, input, cls) => h('label', { class: 'f' + (cls ? ' ' + cls : '') }, label, input);
const inp = (attrs = {}) => h('input', { type: 'text', ...attrs });
function sel(options, value, attrs = {}) { return h('select', attrs, options.map(([v, l]) => h('option', { value: v, selected: String(v) === String(value ?? '') }, l))); }
const pill = (text, cls) => h('span', { class: 'pill' + (cls ? ' ' + cls : '') }, text);
const btn = (label, onclick, cls = 'dark', attrs = {}) => h('button', { type: 'button', class: 'btn ' + cls, onclick, ...attrs }, label);
const spinner = () => h('div', { class: 'spin' });
function tabs(items, current, onPick) {
  return h('div', { class: 'tabs' }, items.map(([k, l]) => h('button', { type: 'button', class: k === current ? 'on' : null, onclick: () => onPick(k) }, l)));
}
let refreshStock = () => reload(); // set by the stock page
/** A tabbed page: keeps the chosen tab in the URL (#/page?tab=x). */
function tabbed(params, items, renderers) {
  const cur = items.some(([k]) => k === params.get('tab')) ? params.get('tab') : items[0][0];
  const body = h('div', null, spinner());
  const root = h('div', null, tabs(items, cur, k => { location.hash = `#/${currentRoute}?tab=${k}`; }), body);
  const filled = Promise.resolve(renderers[cur](params)).then(n => body.replaceChildren(n));
  if (softly) return filled.then(() => root); // an update after a save: swap the page only when the new one is ready
  filled.catch(e => body.replaceChildren(h('div', { class: 'empty' }, e.message)));
  return root;
}
const STATUS_PILL = { paid: 'warn', packed: 'info', shipped: 'info', delivered: 'ok', needs_review: 'bad', pending_payment: '', cancelled: 'bad', expired: '', open: 'ok', scheduled: 'info', closed: '', approved: 'ok', present: 'ok', on_duty: 'info', absent: 'bad', absent_not_closed: 'warn', not_yet: '' };
const statusPill = s => pill(String(s || '').replace(/_/g, ' '), STATUS_PILL[s] ?? '');

// drawer
let drawerDirty = false; // true while a long form (bill, order, pack, profile) has unsaved typing
let wideNext = false; // the next drawer is a wide one (orders and bills)
function openDrawer(title, ...nodes) {
  drawerDirty = false;
  $('drawer').classList.toggle('wideOne', wideNext); wideNext = false;
  $('drawerTitle').textContent = title;
  $('drawerBody').replaceChildren(...nodes.filter(n => n != null && n !== false));
  $('drawer').classList.add('open'); $('drawer').setAttribute('aria-hidden', 'false');
}
function closeDrawer(force) {
  if (force !== true && drawerDirty && !confirm('Leave without saving? What you typed will be lost.')) return;
  drawerDirty = false;
  $('drawer').classList.remove('open'); $('drawer').setAttribute('aria-hidden', 'true');
}
/** Marks the open drawer as unsaved as soon as something is typed or picked in it. */
const guarded = node => { for (const t of ['input', 'change']) node.addEventListener(t, () => (drawerDirty = true)); return node; };
async function drawerLoad(title, loader) {
  openDrawer(title, spinner());
  try { $('drawerBody').replaceChildren(await loader()); } catch (e) { $('drawerBody').replaceChildren(h('div', { class: 'empty' }, e.message)); }
}

// images that need the bearer token (covers, attendance photos)
const blobUrls = new Map();
function authImg(path, alt) {
  const img = h('img', { alt: alt || '' });
  const hit = blobUrls.get(path);
  if (hit) img.src = hit;
  else api(path, undefined, { blob: true }).then(b => { const u = URL.createObjectURL(b); blobUrls.set(path, u); img.src = u; }).catch(() => img.replaceWith(h('span', { class: 'muted small' }, 'no photo')));
  return img;
}
const cover = b => h('div', { class: 'cover' }, b.cover_id ? authImg('books/cover/' + b.cover_id, b.title) : (b.title || '').slice(0, 60));

/** Search box over the catalogue (title, SKU, ISBN, barcode). onPick(book). */
function bookPicker(onPick, placeholder = 'Search book by title, SKU or barcode…') {
  const input = inp({ placeholder, autocomplete: 'off' });
  const list = h('div', { class: 'list', hidden: true });
  let items = [], idx = 0;
  const draw = () => list.replaceChildren(...items.map((b, i) => h('div', { class: i === idx ? 'on' : null, onmousedown: e => { e.preventDefault(); pick(b); } },
    h('b', null, b.title), ' ', h('span', { class: 'muted small' }, `${b.language} · ${b.sku} · ${rs(b.effective_price_paise)} · godown ${n0(b.godown_qty)}`))));
  const pick = b => { onPick(b); input.value = ''; list.hidden = true; input.focus(); };
  const look = async () => {
    const q = input.value.trim().toLowerCase();
    const all = await books();
    if (q !== input.value.trim().toLowerCase() || document.activeElement !== input) return;
    const code = q.toUpperCase().replace(/[^0-9A-Z]/g, '');
    items = all.filter(b => b.title.toLowerCase().includes(q) || b.sku.toLowerCase().includes(q) || (code.length >= 4 && ((b.isbn || '').toUpperCase().replace(/[^0-9A-Z]/g, '') === code || (b.barcodes || []).includes(code)))).slice(0, 12);
    idx = q ? 0 : -1; draw(); list.hidden = !items.length; // nothing is picked by Enter before something is typed
  };
  input.addEventListener('input', look); input.addEventListener('focus', look); // books are suggested at once
  input.addEventListener('keydown', e => {
    if (list.hidden) return;
    if (e.key === 'ArrowDown') { idx = Math.min(idx + 1, items.length - 1); draw(); e.preventDefault(); }
    else if (e.key === 'ArrowUp') { idx = Math.max(idx - 1, 0); draw(); e.preventDefault(); }
    else if (e.key === 'Enter') { if (items[idx]) pick(items[idx]); e.preventDefault(); }
    else if (e.key === 'Escape') list.hidden = true;
  });
  input.addEventListener('blur', () => setTimeout(() => (list.hidden = true), 150));
  return h('div', { class: 'picker grow' }, input, list);
}

/** Editable list of {book, qty} lines with a picker. signed=true allows negative numbers (adjustments). */
function lineEditor({ qtyLabel = 'Qty', signed = false, hint, newBook = false } = {}) {
  let lines = [];
  const body = h('div');
  const draw = () => body.replaceChildren(lines.length ? table(lines, [
    ['Title', l => h('span', null, h('b', null, l.book.title), ' ', h('span', { class: 'muted small' }, l.book.language))],
    ['SKU', l => l.book.sku],
    hint ? ['Available', l => hint(l.book), 'num'] : null,
    [qtyLabel, l => h('input', { type: 'number', value: l.qty, style: 'width:90px', step: 1, min: signed ? null : 0, oninput: e => { l.qty = Number(e.target.value); } }), 'num'],
    ['', l => btn('Remove', () => { lines = lines.filter(x => x !== l); draw(); }, 'danger sm')],
  ].filter(Boolean)) : h('p', { class: 'muted' }, 'Add books with the search box above.'));
  const add = b => {
    const ex = lines.find(l => l.book.id === b.id);
    if (ex) ex.qty += signed ? 0 : 1; else lines.push({ book: b, qty: signed ? 0 : 1 });
    draw();
  };
  const picker = bookPicker(add);
  draw();
  return {
    el: h('div', null, h('div', { class: 'row', style: 'margin-bottom:10px' }, picker), body, newBook ? newBookInline(add) : null),
    lines: () => {
      const out = lines.filter(l => l.qty !== 0);
      for (const l of out) if (!Number.isInteger(l.qty) || (!signed && l.qty < 0)) throw new Error(`Check the quantity for ${l.book.title}`);
      if (!out.length) throw new Error('Add at least one book with a quantity');
      return out;
    },
    clear: () => { lines = []; draw(); },
    units: () => lines.reduce((t, l) => t + (Number(l.qty) || 0), 0),
  };
}

// ===================== router =====================
const ROUTES = {};
let currentRoute = 'home';
// The same order as the phone: the bottom bar first, then the sections under More.
const NAV = [['', ['home', 'inventory', 'allocate', 'reports']], ['More', ['books', 'purchases', 'orders', 'staff', 'payroll', 'stalls', 'profile']]];
const NAV_KEYS = NAV.flatMap(g => g[1]);
const OLD_LINKS = { dashboard: 'home', stock: 'inventory', godown: 'inventory', shifts: 'allocate', sales: 'reports', system: 'reports' };
const canSee = k => ROUTES[k] && (!ROUTES[k].roles || ROUTES[k].roles.includes(S.me.role));
const route = (key, def) => (ROUTES[key] = def);
// Thin line icons for the menu (static, trusted markup).
const svgIcon = d => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linecap="round" stroke-linejoin="round">${d}</svg>`;
const NAV_ICONS = {
  home: svgIcon('<rect x="3" y="3" width="7" height="9" rx="1.5"/><rect x="14" y="3" width="7" height="5" rx="1.5"/><rect x="14" y="12" width="7" height="9" rx="1.5"/><rect x="3" y="16" width="7" height="5" rx="1.5"/>'),
  orders: svgIcon('<path d="M5 7h14l-1.2 11.2a2 2 0 0 1-2 1.8H8.2a2 2 0 0 1-2-1.8z"/><path d="M9 9V6a3 3 0 0 1 6 0v3"/>'),
  reports: svgIcon('<path d="M4 19h16"/><path d="M7 15v-4M12 15V7M17 15v-6"/>'),
  books: svgIcon('<path d="M4 5c3-1.5 6-1.5 8 .5 2-2 5-2 8-.5v14c-3-1.5-6-1.5-8 .5-2-2-5-2-8-.5z"/><path d="M12 5.5v14"/>'),
  inventory: svgIcon('<path d="M3 7l9-4 9 4v10l-9 4-9-4z"/><path d="M3 7l9 4 9-4M12 11v10"/>'),
  purchases: svgIcon('<path d="M2 7h11v9H2zM13 10h4l3 3v3h-7z"/><circle cx="6" cy="18" r="1.8"/><circle cx="16.5" cy="18" r="1.8"/>'),
  staff: svgIcon('<circle cx="9" cy="8" r="3.2"/><path d="M3 20c.5-3.5 3-5.5 6-5.5s5.5 2 6 5.5"/><path d="M16 4.5a3 3 0 0 1 0 6M21 20c-.3-2.6-1.7-4.3-3.6-5"/>'),
  stalls: svgIcon('<path d="M4 10l1.5-5h13L20 10"/><path d="M4 10a2.7 2.7 0 0 0 5.3 0 2.7 2.7 0 0 0 5.4 0 2.7 2.7 0 0 0 5.3 0"/><path d="M5 12v8h14v-8M10 20v-4h4v4"/>'),
  allocate: svgIcon('<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 2"/>'),
  payroll: svgIcon('<rect x="3" y="6" width="18" height="13" rx="2"/><path d="M3 10h18"/><path d="M7 15h3"/>'),
  profile: svgIcon('<circle cx="12" cy="8" r="4"/><path d="M4 21c.8-4 4-6 8-6s7.2 2 8 6"/>'),
};
function buildNav() {
  $('nav').replaceChildren(...NAV.flatMap(([title, keys]) => {
    const links = keys.filter(canSee).map(k => h('a', { href: '#/' + k, 'data-k': k }, h('i', { html: NAV_ICONS[k] }), ROUTES[k].label, h('em', { id: 'badge_' + k, hidden: true })));
    return links.length ? [title ? h('div', { class: 'grp' }, title) : null, ...links].filter(Boolean) : [];
  }));
}
function badge(k, n) { const e = $('badge_' + k); if (e) { e.textContent = n; e.hidden = !n; } }
let softly = false, renderNo = 0;
/** soft: after a save, keep the page and its scroll in view until the new data is ready. */
async function render(soft = false) {
  if (!S.me) return;
  softly = soft; const no = ++renderNo;
  const [path, qs] = (location.hash.replace(/^#\/?/, '') || 'home').split('?');
  let key = path.split('/')[0];
  key = OLD_LINKS[key] || key;
  if (!canSee(key)) key = NAV_KEYS.find(canSee);
  const r = ROUTES[key];
  currentRoute = key;
  document.querySelectorAll('#nav a').forEach(a => a.classList.toggle('on', a.dataset.k === key));
  $('side').classList.remove('open');
  $('title').textContent = r.title || r.label;
  document.title = `${r.title || r.label} · BBT Admin`;
  const page = $('page');
  if (!soft) page.replaceChildren(spinner());
  try {
    const node = await r.render(new URLSearchParams(qs || ''));
    if (no !== renderNo) return; // another page was opened meanwhile
    const tops = soft ? [...page.querySelectorAll('.tbl')].map(t => t.scrollTop) : [], y = scrollY;
    page.replaceChildren(node); page.style.animation = 'none';
    if (soft) { page.querySelectorAll('.tbl').forEach((t, i) => (t.scrollTop = tops[i] || 0)); scrollTo(0, y); }
    else { void page.offsetWidth; page.style.animation = ''; }
  } catch (e) { if (no !== renderNo) return; if (soft) toast(e.message, true); else page.replaceChildren(h('div', { class: 'empty' }, e.message)); }
  finally { if (no === renderNo) softly = false; }
}
const reload = () => render(true);

// ===================== Dashboard =====================
route('home', { label: 'Home', title: 'Dashboard', roles: ['super_admin', 'auditor'], render: async () => {
  const [ov, shop, today, week, review, low, joining, board, buying, asking] = await Promise.all([
    api('admin/overview'), api('shop/admin/summary').catch(() => null),
    api(`reports/sales-summary?from=${istDay()}&to=${istDay()}`), api(`reports/sales-summary?from=${istDay(-6)}&to=${istDay()}`),
    api('payments/razorpay/review').catch(() => []), api('reports/low-stock?threshold=3').catch(() => ({ rows: [] })), isAdmin() ? api('registrations').catch(() => []) : [],
    api('restocks').catch(() => null), api('purchasing/summary').catch(() => null), isAdmin() ? api('extensions?status=pending').catch(() => []) : [],
  ]);
  if (isAdmin()) badge('staff', joining.length);
  const toPack = board?.pending || [], tickets = (board?.tickets || []).filter(t => t.status === 'open');
  badge('allocate', toPack.length + tickets.length + asking.length); badge('purchases', buying?.pending_approval || 0);
  if (shop) badge('orders', shop.to_pack + shop.needs_review);
  const t = today.totals;
  const days = Array.from({ length: 7 }, (_, i) => istDay(i - 6));
  const perDay = Object.fromEntries(days.map(d => [d, 0]));
  for (const r of week.byDay) perDay[r.day] = (perDay[r.day] || 0) + r.total_paise;
  const max = Math.max(1, ...Object.values(perDay));
  const alerts = [
    asking.length ? [`${asking.length} asking for more time`, asking.map(x => `${x.staffName} at ${x.locationName}`).join(', '), 'allocate'] : null,
    toPack.length ? [`Pack books for ${toPack.length} ${toPack.length === 1 ? 'stall' : 'stalls'}`, toPack.map(r => r.locationName).join(', '), 'allocate?tab=restock'] : null,
    tickets.length ? [`${tickets.length} ${tickets.length === 1 ? 'ticket' : 'tickets'} from stalls`, 'Missing or damaged books at ' + [...new Set(tickets.map(t => t.locationName))].join(', '), 'allocate?tab=restock'] : null,
    joining.length ? [`${joining.length} new staff ${joining.length === 1 ? 'registration' : 'registrations'}`, 'Check the details and approve', 'staff?tab=approvals'] : null,
    buying?.pending_approval ? [`${buying.pending_approval} purchase ${buying.pending_approval === 1 ? 'order' : 'orders'} to approve`, "The BBT admin can't send it to the supplier until you approve", 'purchases?tab=orders'] : null,
    ov.shiftsByStatus.open ? null : ['No shift is open', "Sellers can't sell until a shift is opened", 'allocate'],
    ov.books.unpriced ? [`${plural(ov.books.unpriced, 'book')} without a price`, "Sellers can't sell them. Set prices", 'books?show=unpriced'] : null,
  ].filter(Boolean);
  return h('div', null,
    alerts.length ? h('div', { class: 'alerts' }, alerts.map(([t, sub, to]) => h('a', { class: 'alertCard', href: '#/' + to }, h('b', null, t), h('small', null, sub)))) : null,
    h('div', { class: 'kpis' },
      kpi('Stall sales today', rs(t.total_paise), `${t.txns} bills · ${t.books} books`, 'good', () => (location.hash = '#/reports')),
      shop ? kpi('Online today', rs(shop.today_paise), `${shop.today_orders} orders · month ${rs(shop.month_paise)}`, '', () => (location.hash = '#/orders')) : null,
      shop ? kpi('Online to pack / ship', `${shop.to_pack} / ${shop.to_ship}`, shop.needs_review ? `${shop.needs_review} need review` : 'All clear', shop.needs_review ? 'alert' : '', () => (location.hash = '#/orders')) : null,
      kpi('Godown stock', n0(ov.stockUnits.godown), `${ov.locations.godown || 0} godown`),
      kpi('Stall stock', n0(ov.stockUnits.stall), `${ov.locations.stall || 0} stalls`),
      kpi('Books', n0(ov.books.total), `${n0(ov.books.unpriced)} without price`, ov.books.unpriced ? 'alert' : '', () => (location.hash = '#/books?show=unpriced')),
      kpi('Shifts open', n0(ov.shiftsByStatus.open), `${n0(ov.shiftsByStatus.scheduled)} scheduled`, '', () => (location.hash = '#/allocate')),
      kpi('Staff', n0(Object.entries(ov.staffByRole).filter(([r]) => r !== 'super_admin').reduce((s, [, v]) => s + v, 0)), Object.entries(ov.staffByRole).map(([r, n]) => `${n} ${(ROLES[r] || r).toLowerCase()}`).join(' · ')),
      review.length ? kpi('Payments to review', review.length, 'Paid but not recorded', 'alert', () => (location.hash = '#/reports?tab=review')) : null,
      kpi('Low stock at stalls', n0(low.rows.length), 'titles at 3 or fewer', low.rows.length ? 'alert' : '', () => (location.hash = '#/reports?tab=low'))),
    h('div', { class: 'cols2' },
      panel('Stall sales, last 7 days',
        Object.values(perDay).every(v => !v) ? h('div', { class: 'empty' }, 'No stall sales recorded in the last 7 days.') : null,
        h('div', { style: 'display:flex;gap:10px;align-items:end;height:170px;padding-top:10px' }, days.map(d => h('div', { style: 'flex:1;text-align:center' },
          h('div', { class: 'small muted' }, perDay[d] ? rs(perDay[d]) : ''),
          h('div', { title: rs(perDay[d]), style: `height:${Math.max(3, (perDay[d] / max) * 120)}px;background:linear-gradient(180deg,var(--saffron-2),var(--maroon));border-radius:6px 6px 0 0;margin-top:4px` }),
          h('div', { class: 'small' }, new Date(d + 'T00:00').toLocaleDateString('en-IN', { weekday: 'short' }))))),
        h('p', { class: 'muted small' }, `Week: ${rs(week.totals.total_paise)} · cash ${rs(week.totals.cash_paise)} · UPI ${rs(week.totals.upi_paise)} · refunds ${rs(week.totals.refund_paise)}`)),
      panel('Stalls', table(ov.stalls, [['Stall', r => r.name], ['Books', r => n0(r.qty), 'num'], ['Staff', r => r.staff_count, 'num'],
        ['Today', r => rs(today.byDay.filter(x => x.location_id === r.id).reduce((s, x) => s + x.total_paise, 0)), 'num']], { onRow: r => (location.hash = `#/inventory?tab=stock&location=${r.id}`) }))),
    panel('Top titles today', table(today.byTitle.slice(0, 10), [['Title', r => r.title], ['Language', r => r.language], ['Books', r => r.books, 'num'], ['Amount', r => rs(r.total_paise), 'num']], { empty: 'No sales yet today' })));
} });

// ===================== Online orders =====================
const ORDER_FILTERS = [['open', 'To do'], ['paid', 'To pack'], ['packed', 'To ship'], ['shipped', 'Shipped'], ['delivered', 'Delivered'], ['needs_review', 'Needs review'], ['refund_due', 'Refund due'], ['pending_payment', 'Awaiting payment'], ['cancelled', 'Cancelled'], ['all', 'All']];
route('orders', { label: 'Online', title: 'Online orders', roles: ['super_admin', 'godown_manager'], render: async params => {
  const f = params.get('tab') || 'open', q = params.get('q') || '';
  const [s, rows] = await Promise.all([api('shop/admin/summary'), api(`shop/admin/orders?status=${f}&q=${encodeURIComponent(q)}`)]);
  badge('orders', s.to_pack + s.needs_review);
  const search = inp({ placeholder: 'Order no., mobile or name', value: q });
  search.addEventListener('keydown', e => { if (e.key === 'Enter') location.hash = `#/orders?tab=${f}&q=${encodeURIComponent(search.value.trim())}`; });
  return h('div', null,
    h('div', { class: 'kpis' }, kpi('To pack', s.to_pack, null, s.to_pack ? 'alert' : ''), kpi('To ship', s.to_ship), kpi('In transit', s.in_transit),
      kpi('Needs review', s.needs_review, null, s.needs_review ? 'alert' : ''), kpi('Refund due', s.refund_due, null, s.refund_due ? 'alert' : ''),
      kpi('Today', rs(s.today_paise), `${s.today_orders} orders`, 'good'), kpi('This month', rs(s.month_paise)), kpi('Payments', s.payments, s.payments === 'off' ? 'Store cannot take orders' : 'Razorpay', s.payments === 'off' ? 'alert' : '')),
    tabs(ORDER_FILTERS, f, k => (location.hash = `#/orders?tab=${k}`)),
    h('div', { class: 'row', style: 'margin-bottom:12px' }, h('div', { class: 'grow' }, search)),
    table(rows, [['Order', r => h('b', null, r.order_no)], ['Status', r => h('span', null, statusPill(r.status), r.refund_due ? [' ', pill('refund due', 'bad')] : null)],
      ['Customer', r => r.customer_name], ['Mobile', r => r.phone], ['City', r => `${r.city} ${r.pincode}`], ['Books', r => r.items, 'num'],
      ['Total', r => rs(r.total_paise), 'num'], ['Placed', r => fmt(r.created_at)], ['Tracking', r => r.tracking_no]],
    { onRow: r => orderDrawer(r.id), empty: 'No orders in this list' }));
} });
function orderDrawer(id) {
  drawerLoad('Order', async () => {
    const o = await api('shop/admin/orders/' + id);
    $('drawerTitle').textContent = `Order ${o.order_no}`;
    const act = (action, extra = {}) => async e => { const r = await run(e.target, () => mutate('shop/admin/orders/action', { orderId: id, action, ...extra }), `${o.order_no}: done`); if (r) { orderDrawer(id); reload(); } };
    const courier = inp({ value: o.courier || 'India Post' }), tracking = inp({ value: o.tracking_no || '' }), note = h('textarea', { rows: 2, placeholder: 'Internal note' });
    return h('div', null,
      h('p', null, statusPill(o.status), o.refund_due ? [' ', pill('refund due', 'bad')] : null, o.review_reason ? h('div', { class: 'pill bad', style: 'margin-top:8px;white-space:normal' }, o.review_reason) : null),
      h('div', { class: 'cols2' },
        panel('Deliver to', h('pre', { class: 'addr' }, [o.customer_name, o.address_line1, o.address_line2, `${o.city}, ${o.state} ${o.pincode}`, `📞 ${o.phone}`, o.email].filter(Boolean).join('\n')),
          o.customer_note ? h('p', null, h('b', null, 'Customer note: '), o.customer_note) : null),
        panel('Payment', h('dl', { class: 'kv' }, h('dt', null, 'Subtotal'), h('dd', null, rs(o.subtotal_paise)), h('dt', null, 'Delivery'), h('dd', null, rs(o.shipping_paise)),
          h('dt', null, 'Total'), h('dd', null, rs(o.total_paise)), h('dt', null, 'Paid'), h('dd', null, o.paid_at ? `${rs(o.paid_amount_paise)} · ${fmt(o.paid_at)}` : 'Not paid'),
          h('dt', null, 'Razorpay'), h('dd', { class: 'small' }, o.razorpay_payment_id || o.razorpay_order_id || '—'), h('dt', null, 'Ships from'), h('dd', null, o.location_name)))),
      panel('Books', table(o.lines, [['Title', l => l.title], ['Language', l => l.language], ['Qty', l => l.quantity, 'num'], ['Price', l => rs(l.price_paise), 'num'], ['Total', l => rs(l.quantity * l.price_paise), 'num']])),
      panel('Actions',
        o.status === 'paid' ? h('div', { class: 'actions' }, btn('Mark packed', act('pack'), 'dark')) : null,
        ['paid', 'packed'].includes(o.status) ? h('div', { class: 'row', style: 'margin-top:10px' }, field('Courier', courier), field('Tracking number', tracking, 'grow'),
          btn('Mark shipped', e => { if (!tracking.value.trim()) return toast('Enter the tracking number', true); act('ship', { courier: courier.value.trim(), trackingNo: tracking.value.trim() })(e); }, 'primary')) : null,
        o.status === 'shipped' ? h('div', { class: 'actions' }, h('span', null, `${o.courier} · ${o.tracking_no}`), btn('Mark delivered', act('deliver'), 'dark')) : null,
        isAdmin() ? h('div', { class: 'actions' },
          o.status === 'needs_review' ? btn('Retry: take stock now', act('retry'), 'primary') : null,
          ['pending_payment', 'paid', 'packed', 'needs_review', 'expired'].includes(o.status) ? btn('Cancel order', e => { if (confirm(`Cancel ${o.order_no}?${o.stock_taken ? ' The books go back to stock.' : ''}${o.paid_at ? ' A refund will be marked due.' : ''}`)) act('cancel')(e); }, 'danger') : null,
          o.refund_due ? btn('Refund done in Razorpay', act('refunded'), 'ghost') : null) : null,
        h('div', { class: 'row', style: 'margin-top:12px' }, field('Note', note, 'grow'), btn('Save note', e => { if (!note.value.trim()) return; act('note', { note: note.value.trim() })(e); }, 'ghost')),
        o.admin_note ? h('p', { class: 'muted' }, 'Note: ', o.admin_note, o.updated_by_name ? ` (${o.updated_by_name})` : '') : null));
  });
}

// ===================== Sales =====================
route('reports', { label: 'Reports', roles: ['super_admin', 'auditor'], render: params => tabbed(params,
  [['summary', 'Sales'], ['stalls', 'By stall'], ['staff', 'By staff'], ['books', 'By book'], ['value', 'Stock value'], ['low', 'Low stock'], ['cash', 'Cash'], isAdmin() ? ['review', 'UPI review'] : null, isAdmin() ? ['errors', 'App errors'] : null, ['recent', 'Bills']].filter(Boolean), {
  errors: () => appErrors(),
  stalls: stallReport, staff: staffReport, books: bookReport,
  summary: async p => {
    const from = inp({ type: 'date', value: p.get('from') || istDay(-6) }), to = inp({ type: 'date', value: p.get('to') || istDay() });
    const locs = (await locations()).filter(l => l.kind === 'stall');
    const loc = sel([['', 'All stalls'], ...locs.map(l => [l.id, l.name])], p.get('location') || '');
    const out = h('div', null, spinner());
    const load = async () => {
      try {
        const r = await api(`reports/sales-summary?from=${from.value}&to=${to.value}${loc.value ? '&locationId=' + loc.value : ''}`);
        const t = r.totals;
        out.replaceChildren(
          h('div', { class: 'kpis' }, kpi('Sales', rs(t.total_paise), `${t.txns} bills`, 'good'), kpi('Cash', rs(t.cash_paise)), kpi('UPI', rs(t.upi_paise), upiSplit(t.upi_paise, t.offline_paise)), kpi('Books', n0(t.books)),
            kpi('Refunds', rs(t.refund_paise), `${t.books_returned} books back`), kpi('Discounts', rs(t.discount_paise), `${t.discounted} bills`), kpi('Donations', rs(t.donation_paise || 0), `free items ${rs(t.offer_value_paise || 0)}`), kpi('Net', rs(t.net_paise)), kpi('Voided', t.voided, null, t.voided ? 'alert' : '')),
          h('div', { class: 'cols2' },
            panel('By day and stall', table(r.byDay, [['Day', x => fmtDay(x.day)], ['Stall', x => x.location_name], ['Bills', x => x.txns, 'num'], ['Books', x => x.books, 'num'], ['Cash', x => rs(x.cash_paise), 'num'], ['UPI', x => rs(x.upi_paise), 'num'], ['Offline QR', x => (x.offline_paise ? rs(x.offline_paise) : ''), 'num'], ['Net', x => rs(x.net_paise), 'num']])),
            panel('Top titles', table(r.byTitle, [['Title', x => x.title], ['Language', x => x.language], ['Books', x => x.books, 'num'], ['Amount', x => rs(x.total_paise), 'num']]))));
      } catch (e) { out.replaceChildren(h('div', { class: 'empty' }, e.message)); }
    };
    load();
    return h('div', null, panel(null, h('div', { class: 'row' }, field('From', from), field('To', to), field('Stall', loc), btn('Show', load, 'dark'))), out);
  },
  recent: async () => {
    const [rows, locs, staff] = await Promise.all([api('sales?limit=200'), locations(), staffList()]);
    const who = id => { const s = staff.find(x => x.id === id); return s ? s.full_name || s.username : '—'; };
    const no = inp({ placeholder: 'Bill number', inputmode: 'numeric' });
    const go = async e => { const s = await run(e?.target, () => api('sales/by-receipt/' + encodeURIComponent(no.value.trim()))); if (s) saleDrawer(s.id); };
    no.addEventListener('keydown', e => { if (e.key === 'Enter') go(); });
    return h('div', null, panel(null, h('div', { class: 'row' }, field('Find a bill', no), btn('Open', go))), table(rows, [['Bill', r => r.receipt_no ? '#' + r.receipt_no : '—'], ['When', r => fmt(r.created_at)], ['Stall', r => locName(locs, r.location_id)], ['Seller', r => who(r.seller_id)],
      ['Pay', payLabel], ['Total', r => rs(r.total_paise), 'num'], ['', r => (r.voided_at ? pill('voided', 'bad') : null)]], { onRow: r => saleDrawer(r.id) }));
  },
  review: async () => {
    const rows = await api('payments/razorpay/review');
    return h('div', null, h('p', { class: 'muted' }, 'Customers paid by Razorpay QR or EMI link, but the sale could not be recorded (stock gone, shift closed or amount changed). Refund them in the Razorpay dashboard, or record the sale by hand.'),
      table(rows, [['When', r => fmt(r.createdAt)], ['Stall', r => r.locationName], ['Seller', r => r.seller], ['Paid', r => rs(r.paidAmountPaise), 'num'], ['Razorpay payment', r => r.paymentId], ['Reason', r => r.reviewReason]], { empty: 'Nothing to review' }));
  },
  value: async () => {
    const r = await api('reports/stock-value');
    return h('div', null, h('div', { class: 'kpis' }, kpi('All books', n0(r.total.units)), kpi('Total value', rs(r.total.value_paise), 'at today\'s prices', 'good')),
      table(r.locations, [['Location', l => l.name], ['Kind', l => l.kind], ['Titles', l => n0(l.titles), 'num'], ['Books', l => n0(l.units), 'num'], ['Value', l => rs(l.value_paise), 'num'], ['Unpriced books', l => (l.unpriced_units ? h('span', { style: 'color:var(--warn)' }, n0(l.unpriced_units)) : '0'), 'num']],
        { onRow: l => (location.hash = `#/inventory?tab=stock&location=${l.id}`) }));
  },
  low: async () => {
    const th = inp({ type: 'number', value: 3, style: 'width:80px' }), out = h('div', null, spinner());
    const load = async () => {
      const r = await api(`reports/low-stock?threshold=${th.value}`);
      out.replaceChildren(table(r.rows, [['Stall', x => x.location_name], ['Title', x => x.title], ['Language', x => x.language], ['Sold in 30 days', x => x.sold_30d, 'num'], ['At stall', x => h('b', { style: 'color:var(--bad)' }, x.stall_qty), 'num'], ['In godown', x => n0(x.godown_qty), 'num']], { empty: 'No stall is running low' }));
    };
    load();
    return h('div', null, panel(null, h('div', { class: 'row' }, field('Show titles with this many or fewer', th), btn('Show', load), btn('Make a challan →', () => (location.hash = '#/inventory?tab=dispatch'), 'ghost'))), out);
  },
  cash: async p => {
    const from = inp({ type: 'date', value: istDay(-30) }), to = inp({ type: 'date', value: istDay() }), only = h('input', { type: 'checkbox', checked: true });
    const out = h('div', null, spinner());
    const load = async () => {
      try {
        const r = await api(`reports/cash-differences?from=${from.value}&to=${to.value}&onlyMismatch=${only.checked}`);
        out.replaceChildren(h('div', { class: 'kpis' }, kpi('Net cash difference', rs(r.net.cash_diff_paise), null, r.net.cash_diff_paise < 0 ? 'alert' : ''), kpi('Net UPI difference', rs(r.net.upi_diff_paise), null, r.net.upi_diff_paise < 0 ? 'alert' : '')),
          table(r.rows, [['Day', x => fmtDay(x.business_date)], ['Stall', x => x.location_name], ['Cash expected', x => rs(x.expected_cash_paise), 'num'], ['Counted', x => rs(x.counted_cash_paise), 'num'],
            ['Diff', x => h('b', { style: x.cash_diff_paise < 0 ? 'color:var(--bad)' : '' }, rs(x.cash_diff_paise)), 'num'], ['UPI expected', x => rs(x.expected_upi_paise), 'num'], ['Declared', x => rs(x.declared_upi_paise), 'num'],
            ['Diff', x => rs(x.upi_diff_paise), 'num'], ['Closed by', x => x.closed_by], ['Notes', x => x.notes]], { empty: 'All shifts balanced' }));
      } catch (e) { out.replaceChildren(h('div', { class: 'empty' }, e.message)); }
    };
    load();
    return h('div', null, panel(null, h('div', { class: 'row' }, field('From', from), field('To', to), h('label', { class: 'chk' }, only, 'Only shifts that do not match'), btn('Show', load))), out);
  },
}) });
/** A customer brings books back: part of a bill, refunded from the shift that is open now at the same stall. */
function returnPanel(s, after) {
  const lines = s.lines.filter(l => l.quantity > (l.returnedQty || 0)).map(l => ({ l, left: l.quantity - (l.returnedQty || 0), n: inp({ type: 'number', min: 0, max: l.quantity - (l.returnedQty || 0), value: 0, style: 'width:80px' }) }));
  if (!lines.length) return null;
  const method = sel([['cash', 'Cash'], ['upi', 'UPI']]), reason = inp({ placeholder: 'Damaged, duplicate, wrong language…' });
  if (!s.openShift) return panel('Customer return', h('p', { class: 'muted small' }, `Open a shift at ${s.locationName} to take books back: the refund comes from today's money there.`));
  return panel('Customer return', h('p', { class: 'muted small' }, 'Write how many copies come back. They return to the stock of this stall. Within 30 days of the sale.'),
    table(lines, [['Book', x => x.l.title], ['Can return', x => x.left, 'num'], ['Coming back', x => x.n, 'num']]),
    h('div', { class: 'row' }, field('Refund by', method), field('Reason', reason, 'grow'), btn('Take return', async e => {
      const back = lines.map(x => ({ bookId: x.l.bookId, quantity: Number(x.n.value || 0), left: x.left }));
      if (back.some(x => !Number.isInteger(x.quantity) || x.quantity < 0 || x.quantity > x.left)) return toast('Check the numbers', true);
      const send = back.filter(x => x.quantity).map(({ bookId, quantity }) => ({ bookId, quantity }));
      if (!send.length) return toast('Write how many copies come back', true);
      if (!reason.value.trim()) return toast('Write a reason', true);
      if (await run(e.target, () => mutate('returns', { saleId: s.id, shiftId: s.openShift.id, lines: send, refundMethod: method.value, reason: reason.value.trim() }), r => `Return saved. Give back ${rs(r.refundPaise)} by ${r.refundMethod.toUpperCase()}`)) after();
    }, 'primary')));
}
function saleDrawer(id) {
  drawerLoad('Bill', async () => {
    const [s, shifts] = await Promise.all([api('sales/' + id), isAdmin() ? api('shifts') : []]);
    s.openShift = shifts.find(x => x.location_id === s.locationId && x.status === 'open');
    $('drawerTitle').textContent = `Bill #${s.receiptNo || '—'}`;
    const reason = inp({ placeholder: 'Why is this bill being voided?' });
    return h('div', null,
      h('dl', { class: 'kv' }, h('dt', null, 'Stall'), h('dd', null, s.locationName), h('dt', null, 'Seller'), h('dd', null, s.seller), h('dt', null, 'When'), h('dd', null, fmt(s.createdAt)),
        h('dt', null, 'Payment'), h('dd', null, s.payments.map(p => `${p.qrCodeId ? 'Offline QR' : p.method === 'upi' ? 'Online' : p.method === 'emi' ? 'EMI' : 'Cash'} ${rs(p.amountPaise)}`).join(' + ')), h('dt', null, 'Total'), h('dd', null, rs(s.totalPaise), s.discountPaise ? ` (discount ${rs(s.discountPaise)}${s.discountReason ? ': ' + s.discountReason : ''})` : ''),
        s.offers?.length ? [h('dt', null, 'Free items'), h('dd', null, s.offers.map(o => `${o.title} × ${o.quantity}`).join(', '))] : null,
        s.donationPaise ? [h('dt', null, 'Donation'), h('dd', null, `${rs(s.donationPaise)} (included in the total)`)] : null,
        s.customerName || s.customerPhone ? [h('dt', null, 'Customer'), h('dd', null, [s.customerName, s.customerPhone].filter(Boolean).join(' · '))] : null,
        s.voidedAt ? [h('dt', null, 'Voided'), h('dd', { style: 'color:var(--bad)' }, `${fmt(s.voidedAt)} · ${s.voidReason}`)] : null,
        s.returnedPaise ? [h('dt', null, 'Returned'), h('dd', null, rs(s.returnedPaise))] : null),
      panel('Books', table(s.lines, [['Title', l => l.title], ['Qty', l => l.quantity, 'num'], ['Price', l => rs(l.pricePaise), 'num'], ['Total', l => rs(l.lineTotalPaise), 'num'], ['Returned', l => l.returnedQty || '', 'num']])),
      isAdmin() && !s.voidedAt ? returnPanel(s, () => { saleDrawer(id); reload(); }) : null,
      isAdmin() && !s.voidedAt && !s.returnedPaise ? panel('Void this bill', h('p', { class: 'muted small' }, 'Only while the shift is open. The books go back to the stall and the money is shown as refunded.'),
        h('div', { class: 'row' }, h('div', { class: 'grow' }, reason), btn('Void bill', async e => { if (!reason.value.trim()) return toast('Write a reason', true); if (!confirm('Void this whole bill?')) return; if (await run(e.target, () => mutate('sales/void', { saleId: id, reason: reason.value.trim() }), 'Bill voided')) saleDrawer(id); }, 'danger'))) : null);
  });
}

// ===================== Books =====================
const OLD_SHOW = { unpriced: 'nomin', stallprice: 'nomin,stalls', out: 'noqty', godown: 'godown', stalls: 'stalls', nocover: 'nocover' };
route('books', { label: 'Books', roles: ['super_admin', 'auditor'], render: async params => {
  const all = await books();
  const q = inp({ placeholder: 'Search title, SKU, ISBN or barcode', value: params.get('q') || '' });
  const out = h('div'), units = b => b.godown_qty + b.stall_qty;
  if (OLD_SHOW[params.get('show')]) params.set('only', OLD_SHOW[params.get('show')]); // links from the dashboard
  const f = facets([...PRICE_FLAGS, { key: 'noqty', label: 'No quantity', group: 'Quantity', test: b => units(b) <= 0 }, { key: 'godown', label: 'In godown', group: 'Quantity', test: b => b.godown_qty > 0 }, { key: 'stalls', label: 'At stalls', group: 'Quantity', test: b => b.stall_qty > 0 },
    { key: 'nocover', label: 'No cover photo', group: 'Photo', test: b => !b.cover_id }], params, () => { keep(); draw(); });
  const keep = () => history.replaceState(null, '', '#/books' + (f.query() ? '?' + f.query() : ''));
  const draw = () => {
    const s = q.value.trim().toLowerCase(), code = s.toUpperCase().replace(/[^0-9A-Z]/g, '');
    const rows = f.apply(all.filter(b => (!s || b.title.toLowerCase().includes(s) || b.sku.toLowerCase().includes(s) || (code.length >= 4 && ((b.isbn || '').toUpperCase().replace(/[^0-9A-Z]/g, '').includes(code) || (b.barcodes || []).some(c => c.includes(code)))))));
    out.replaceChildren(h('p', { class: 'muted small' }, `${rows.length} of ${all.length} titles${rows.length > 400 ? ', the first 400 are shown' : ''}`), f.pills, table(rows.slice(0, 400), [
      ['', b => h('div', { class: 'thumb' }, cover(b))], ['Title', b => h('b', null, b.title)], ['Language', b => b.language], ['SKU', b => b.sku],
      ['Minimum', b => (noMinimum(b) ? pill('no price', 'warn') : rs(b.effective_price_paise)), 'num'], ['Maximum', b => (noMaximum(b) ? '' : rs(b.max_price_paise)), 'num'], ['Godown', b => n0(b.godown_qty), 'num'], ['Stalls', b => n0(b.stall_qty), 'num'],
      ['Barcodes', b => (b.barcodes || []).length || (b.isbn ? 'ISBN' : pill('none', 'warn'))]], { onRow: b => bookDrawer(b.id), empty: 'No books match. Remove a filter to see more.' }));
  };
  q.addEventListener('input', draw);
  draw();
  return h('div', null, panel(null, h('div', { class: 'row' }, h('div', { class: 'grow wideInput' }, f.langBox(q)),
    isAdmin() ? btn('+ New book', newBookDrawer, 'primary') : null, isAdmin() ? btn('Not selling', inactiveBooksDrawer, 'ghost') : null)), h('div', { class: 'withFacets' }, f.side, out));
} });
function newBookDrawer() {
  const f = { sku: inp(), title: inp(), language: inp({ value: 'English' }), isbn: inp(), price: inp({ inputmode: 'decimal', placeholder: '₹' }), barcode: inp({ placeholder: 'Scan or type (optional)' }), max: inp({ inputmode: 'decimal', placeholder: 'empty = one price' }), cover: h('input', { type: 'file', accept: 'image/*' }) };
  openDrawer('New book', panel(null, h('div', { class: 'cols2' }, field('Title', f.title), field('Language', f.language), field('SKU', f.sku), field('ISBN', f.isbn), field('Minimum price (₹)', f.price), field('Maximum price (₹)', f.max), field('Barcode', f.barcode), field('Cover photo', f.cover)),
    h('div', { class: 'actions' }, btn('Create book', async e => {
      let max;
      try { max = f.max.value.trim() ? toPaise(f.max.value) : null; if (max && !(max >= toPaise(f.price.value))) throw new Error('The maximum price cannot be below the minimum'); } catch (x) { return toast(x.message, true); }
      const r = await run(e.target, () => mutate('books/create', { sku: f.sku.value.trim(), title: f.title.value.trim(), language: f.language.value.trim(), isbn: f.isbn.value.trim() || undefined, pricePaise: f.price.value.trim() ? toPaise(f.price.value) : 0, barcode: f.barcode.value.trim() || undefined }), 'Book created');
      if (!r) return;
      // The book exists now; a problem with the extras is shown and can be fixed on the book page that opens.
      if (max) await run(null, () => mutate('books/offer-setup', { bookId: r.book.id, maxPricePaise: max, offerItem: false }));
      if (f.cover.files[0]) await run(null, async () => mutate('books/cover', { bookId: r.book.id, photo: await fileToJpeg(f.cover.files[0]) }));
      forget('books'); bookDrawer(r.book.id); reload();
    }, 'primary'))));
}
function inactiveBooksDrawer() {
  drawerLoad('Not selling', async () => {
    const rows = await api('books/inactive');
    return table(rows, [['Title', b => b.title], ['Language', b => b.language], ['SKU', b => b.sku], ['Godown', b => b.godown_qty, 'num'], ['Stalls', b => b.stall_qty, 'num'],
      ['', b => btn('Switch on', async e => { if (await run(e.target, () => mutate('books/update', { bookId: b.id, active: true }), 'Book is back on')) { forget('books'); inactiveBooksDrawer(); reload(); } }, 'ghost sm')]], { empty: 'No switched-off books' });
  });
}
async function fileToJpeg(file, max = 1000) {
  const img = await createImageBitmap(file);
  const k = Math.min(1, max / Math.max(img.width, img.height));
  const c = h('canvas', { width: Math.round(img.width * k), height: Math.round(img.height * k) });
  const g = c.getContext('2d');
  g.fillStyle = '#fff'; g.fillRect(0, 0, c.width, c.height); // a see-through PNG would turn black
  g.drawImage(img, 0, 0, c.width, c.height);
  return c.toDataURL('image/jpeg', 0.85);
}
function bookDrawer(id) {
  drawerLoad('Book', async () => {
    const [d, shopBook] = await Promise.all([api(`books/${id}/detail`), api('shop/books/' + id).catch(() => null)]);
    const b = d.book;
    $('drawerTitle').textContent = b.title;
    const after = () => { forget('books'); bookDrawer(id); reload(); };
    const f = { title: inp({ value: b.title }), language: inp({ value: b.language }), sku: inp({ value: b.sku }), isbn: inp({ value: b.isbn || '' }) };
    const price = inp({ inputmode: 'decimal', placeholder: '₹' }), from = inp({ type: 'date', value: istDay() });
    const maxPrice = inp({ inputmode: 'decimal', placeholder: 'empty = one price', value: b.max_price_paise ? String(b.max_price_paise / 100) : '' }), offerItem = h('input', { type: 'checkbox', checked: !!b.offer_item });
    const code = inp({ placeholder: 'Scan or type a barcode' });
    const file = h('input', { type: 'file', accept: 'image/*', hidden: true });
    file.addEventListener('change', async () => {
      if (!file.files[0]) return;
      const photo = await fileToJpeg(file.files[0]);
      if (await run(null, () => mutate('books/cover', { bookId: id, photo }), 'Cover saved')) after();
    });
    const featured = h('input', { type: 'checkbox', checked: !!b.shop_featured }), desc = h('textarea', { rows: 4, value: b.description || '', placeholder: 'A few lines about this book for the online store' });
    const admin = isAdmin();
    return h('div', null,
      h('div', { style: 'display:grid;grid-template-columns:160px 1fr;gap:18px;margin-bottom:18px' },
        h('div', null, cover(b), admin ? h('div', { class: 'actions' }, btn(b.cover_id ? 'Change cover' : 'Add cover', () => file.click(), 'ghost sm'),
          b.cover_id ? btn('Remove', async e => { if (await run(e.target, () => mutate('books/cover', { bookId: id, photo: null }), 'Cover removed')) after(); }, 'danger sm') : null, file) : null),
        h('div', null, h('div', { class: 'kpis' }, kpi('Selling price', b.effective_price_paise > 0 ? rs(b.effective_price_paise) : 'Not set', null, b.effective_price_paise > 0 ? 'good' : 'alert'),
          kpi('In stock', n0(d.stock.reduce((s, x) => s + x.quantity, 0)), `${d.stock.length} places`)),
          b.active ? pill('active', 'ok') : pill('switched off', 'bad'), ' ', shopBook ? pill('on the online store', 'gold') : pill('not on the online store'))),
      admin ? panel('Details', h('div', { class: 'cols2' }, field('Title', f.title), field('Language', f.language), field('SKU', f.sku), field('ISBN', f.isbn)),
        h('div', { class: 'actions' }, btn('Save details', async e => { if (await run(e.target, () => mutate('books/update', { bookId: id, title: f.title.value.trim(), language: f.language.value.trim(), sku: f.sku.value.trim(), isbn: f.isbn.value.trim() || null }), 'Saved')) after(); }),
          btn(b.active ? 'Switch off this book' : 'Switch on', async e => { if (b.active && !confirm('Switch off this book? It disappears from selling and the store.')) return; if (await run(e.target, () => mutate('books/update', { bookId: id, active: !b.active }), 'Updated')) after(); }, b.active ? 'danger' : 'ghost'))) : null,
      panel('Price', admin ? h('div', { class: 'row' }, field('New minimum price (₹)', price), field('From date', from), btn('Set price', async e => {
        if (await run(e.target, () => mutate('books/price', { bookId: id, pricePaise: toPaise(price.value), effectiveFrom: from.value }), 'Price saved')) after();
      }, 'primary')) : null,
        admin ? h('div', { class: 'row', style: 'margin-top:10px' }, field('Maximum price (₹)', maxPrice), h('label', { class: 'chk' }, offerItem, 'Show in Available offers'), btn('Save maximum and offer', async e => {
          if (await run(e.target, () => mutate('books/offer-setup', { bookId: id, maxPricePaise: maxPrice.value.trim() ? toPaise(maxPrice.value) : null, offerItem: offerItem.checked }), 'Saved')) after();
        })) : null,
        h('div', { style: 'margin-top:10px' }, table(d.prices, [['From', p => fmtDay(p.effective_from)], ['Price', p => rs(p.price_paise), 'num'], ['', p => (p.upcoming ? pill('upcoming', 'info') : null)]], { empty: 'No price history' }))),
      panel('Barcodes', table(d.barcodes, [['Code', c => h('code', null, c.code)], ['Added by', c => c.added_by || (c.removable ? '—' : 'ISBN')], ['When', c => (c.created_at ? fmtDay(c.created_at) : '')],
        ['', c => (admin && c.removable ? btn('Remove', async e => { if (await run(e.target, () => mutate('barcodes/unlink', { code: c.code }), 'Barcode removed')) after(); }, 'danger sm') : null)]], { empty: 'No barcode yet' }),
        admin ? h('div', { class: 'row', style: 'margin-top:10px' }, h('div', { class: 'grow' }, code), btn('Link barcode', async e => { if (await run(e.target, () => mutate('barcodes', { code: code.value.trim(), bookId: id }), 'Barcode linked')) after(); })) : null),
      panel('Stock', table(d.stock, [['Location', s => s.name], ['Kind', s => s.kind], ['Qty', s => n0(s.quantity), 'num'], ['', s => btn('History', () => ledgerDrawer(s.location_id, id, `${b.title} · ${s.name}`), 'ghost sm')]], { empty: 'No stock anywhere' })),
      admin ? panel('Online store', h('p', { class: 'muted small' }, shopBook ? 'Shown on the store because it has a price.' : 'Not shown: set a price to list it.'),
        h('label', { class: 'chk' }, featured, 'Feature on the store home page'), field('Description', desc),
        h('div', { class: 'actions' }, btn('Save store details', async e => { if (await run(e.target, () => mutate('shop/admin/books', { bookId: id, featured: featured.checked, description: desc.value }), 'Store details saved')) after(); }, 'dark'),
          shopBook ? h('a', { class: 'btn ghost', href: `/#/book/${id}`, target: '_blank' }, 'View on store ↗') : null)) : null);
  });
}
function ledgerDrawer(locationId, bookId, title) {
  drawerLoad(title, async () => {
    const r = await api(`ledger?locationId=${locationId}&bookId=${bookId}&limit=300`);
    const KIND = { receipt: 'Received', dispatch: 'Sent out', transfer_receipt: 'Received (challan)', sale: 'Sold', return: 'Returned', adjustment: 'Adjusted', transit_restore: 'Restored', count: 'Stock count', sale_void: 'Bill voided', sale_return: 'Customer return', online_sale: 'Online order', online_cancel: 'Online cancelled' };
    return h('div', null, h('div', { class: 'kpis' }, kpi('Now', n0(r.currentQty)), r.unrecordedOpening ? kpi('Opening stock', n0(r.unrecordedOpening), 'loaded before history') : null),
      table(r.movements, [['When', m => fmt(m.created_at)], ['What', m => KIND[m.kind] || m.kind], ['Change', m => h('b', { style: m.delta < 0 ? 'color:var(--bad)' : 'color:var(--ok)' }, (m.delta > 0 ? '+' : '') + m.delta), 'num'], ['Balance', m => n0(m.balance), 'num'], ['By', m => m.actor]], { empty: 'No movements' }));
  });
}

// ===================== Stock =====================
const keeper = () => ['super_admin', 'godown_manager'].includes(S.me.role);
route('inventory', { label: 'Inventory', roles: ['super_admin', 'auditor', 'godown_manager'], render: params => tabbed(params,
  [['stock', 'Stock'], ['stalls', 'Stalls'], keeper() ? ['receive', 'Receive'] : null, ['dispatch', 'Dispatch'], ['challans', 'Challans'], ['counts', 'Counts'], ['ledger', 'Ledger'], keeper() ? ['codes', 'Barcodes'] : null, ['adjust', 'Changes']].filter(Boolean), {
  ledger: async () => {
    const [locs, all] = await Promise.all([locations(), books()]);
    const loc = sel(locs.map(l => [l.id, `${l.name} (${l.kind})`]), locs.find(l => l.kind === 'godown')?.id), title = h('b', null, 'No book chosen');
    let book = null;
    return panel('Stock history', h('p', { class: 'muted small' }, 'Every copy that came in or went out of one place: received, sent, sold, returned and counted.'),
      h('div', { class: 'row' }, field('Place', loc), bookPicker(b => { book = b; title.textContent = `${b.title} (${b.language})`; }), btn('Show history', () => (book ? ledgerDrawer(loc.value, book.id, `${book.title} · ${locName(locs, loc.value)}`) : toast('Choose a book first', true)))),
      h('p', null, title, ' ', h('span', { class: 'muted small' }, `${n0(all.length)} books to choose from`)));
  },
  stalls: async () => {
    const [locs, rows] = await Promise.all([locations(), api('stock')]);
    const q = inp({ placeholder: 'Search stall' }), out = h('div');
    const list = locs.filter(l => l.kind === 'stall').sort((a, b) => a.name.localeCompare(b.name)).map(l => {
      const here = rows.filter(r => r.location_id === l.id && r.quantity > 0);
      return { ...l, titles: here.length, books: here.reduce((t, r) => t + r.quantity, 0), value: here.reduce((t, r) => t + r.quantity * Math.max(0, Number(r.effective_price_paise) || 0), 0) };
    });
    const sum = k => list.reduce((t, l) => t + l[k], 0);
    const draw = () => out.replaceChildren(table(list.filter(l => l.name.toLowerCase().includes(q.value.trim().toLowerCase())),
      [['Stall', l => h('b', null, l.name)], ['Titles', l => n0(l.titles), 'num'], ['Books', l => (l.books ? n0(l.books) : pill('no books', 'warn')), 'num'], ['Value', l => rs(l.value), 'num']],
      { onRow: l => (location.hash = `#/inventory?tab=stock&location=${l.id}`), empty: 'No stall with this name' }));
    q.addEventListener('input', draw); draw();
    return h('div', null, h('div', { class: 'kpis' }, kpi('Stalls', n0(list.length)), kpi('Books at the stalls', n0(sum('books'))), kpi('Empty stalls', n0(list.filter(l => !l.books).length)), kpi('Value', rs(sum('value')))),
      panel(null, h('p', { class: 'muted small' }, 'Click a stall to see its books, change a count or add stock.'), q), out);
  },
  stock: async p => {
    const load = () => Promise.all([api('stock'), isAdmin() ? api('restocks').catch(() => null) : null]);
    const locs = await locations();
    let [rows, board] = await load();
    const loc = sel(locs.map(l => [l.id, `${l.name} (${l.kind})`]), p.get('location') || locs.find(l => l.kind === 'godown')?.id);
    const q = inp({ placeholder: 'Search title, language or barcode' }), out = h('div');
    const f = facets([...PRICE_FLAGS, { key: 'noqty', label: 'No quantity', group: 'Quantity', test: r => r.quantity <= 0, off: r => r.quantity > 0 },
      { key: 'nocover', label: 'No cover photo', group: 'Sell screen', test: r => !r.cover_id }, { key: 'ontop', label: 'Kept on top', group: 'Sell screen', test: r => r.pinned }], p, () => { keep(); draw(); });
    const keep = () => history.replaceState(null, '', `#/inventory?tab=stock&location=${loc.value}${f.query() ? '&' + f.query() : ''}`);
    const draw = changed => {
      const s = q.value.trim().toLowerCase();
      const list = f.apply(rows.filter(r => r.location_id === loc.value && (!s || [r.title, r.language, r.sku, ...(r.barcodes || [])].some(v => String(v || '').toLowerCase().includes(s))))).sort((a, b) => a.title.localeCompare(b.title));
      const top = changed ? out.querySelector('.tbl')?.scrollTop || 0 : 0;
      const place = locs.find(l => l.id === loc.value);
      const left = kpi('No barcode', n0(list.filter(noBarcode).length)), scanned = () => { left.querySelector('b').textContent = n0(list.filter(noBarcode).length); };
      out.replaceChildren(isAdmin() && place ? placeTools(place, locs, rows, board?.pending || []) : '', h('div', { class: 'kpis' }, kpi('Titles', n0(list.length)), left, kpi('Unpriced', n0(list.filter(noMinimum).length))), f.pills,
        table(list.slice(0, 500), [['Title', r => (r.pinned ? h('span', null, r.title, ' ', pill('on top', 'gold')) : r.title)], ['Language', r => r.language], ['Qty', r => n0(r.quantity), 'num'], ['Minimum', r => (r.effective_price_paise > 0 ? rs(r.effective_price_paise) : pill('no price', 'warn')), 'num'], ['Maximum', r => (r.max_price_paise > r.effective_price_paise ? rs(r.max_price_paise) : ''), 'num'], ['Barcode', r => (keeper() ? scanButton(r, rows, scanned) : noBarcode(r) ? pill('none', 'warn') : (r.barcodes || [])[0] || 'ISBN'), 'num']],
          { onRow: r => (isAdmin() ? quantityDrawer(r, locs) : ledgerDrawer(r.location_id, r.book_id, `${r.title} · ${locName(locs, r.location_id)}`)), empty: f.query() || s ? 'No books match. Remove a filter to see more.' : 'No stock here' }));
      if (changed) { const t = out.querySelector('.tbl'); t.scrollTop = top; t.querySelectorAll('tbody tr')[list.findIndex(r => r.book_id === changed)]?.classList.add('justSaved'); }
    };
    // After a save only the numbers and the table are drawn again: the place, the search and the scroll stay.
    refreshStock = async bookId => { if (!out.isConnected) return reload(); [rows, board] = await load(); draw(bookId || 'all'); };
    // The place is kept in the address, so Refresh and Back open the same stall.
    loc.addEventListener('change', () => { keep(); draw(); });
    q.addEventListener('input', () => draw()); draw(); setTimeout(() => out.classList.add('still'), 900);
    return h('div', null, panel(null, h('div', { class: 'wideFind' }, field('Location', loc), field('Search', f.langBox(q)))), h('div', { class: 'withFacets' }, f.side, out));
  },
  codes: async p => {
    const [r, recent, round] = await Promise.all([api('barcodes/coverage'), api('barcodes/recent'), scanRound(p)]);
    const paste = h('textarea', { rows: 5, placeholder: 'SKU, barcode' }), result = h('div');
    const c = r.counts || r;
    return h('div', null, h('div', { class: 'kpis' }, Object.entries(c).filter(([, v]) => typeof v === 'number').map(([k, v]) => kpi(k.replace(/_/g, ' '), n0(v)))),
      round,
      panel('Linked lately', h('p', { class: 'muted small' }, 'Who gave which book its barcode. Undo a wrong one.'),
        table(recent, [['Book', x => `${x.title} (${x.language})`], ['Barcode', x => h('code', null, x.code)], ['By', x => x.by_name + (x.by_role === 'seller' ? ' while selling' : '')], ['When', x => fmt(x.created_at)],
          ['', x => btn('Undo', async e => { if (await run(e.target, () => mutate('barcodes/unlink', { code: x.code }), `Undone: ${x.title}`)) { forget('books'); reload(); } }, 'danger sm')]], { empty: 'No barcodes linked yet' })),
      isAdmin() ? panel('Bulk import', h('p', { class: 'muted small' }, 'Paste two columns from a spreadsheet: SKU, barcode. One book per line.'), h('div', { class: 'wide' }, paste),
        h('div', { class: 'actions' }, btn('Import', async e => {
          const rows = paste.value.split('\n').map(l => l.split(/[\t,]/).map(c => c.trim())).filter(c => c[0] && c[1]).map(c => ({ sku: c[0], code: c[1] }));
          if (!rows.length) return toast('Paste lines like: SKU, barcode', true);
          const x = await run(e.target, () => mutate('barcodes/import', { rows }), v => `Linked ${v.linked}`);
          if (x) { forget('books'); result.replaceChildren(h('p', null, `Linked ${x.linked}, already there ${x.already ?? 0}`), (x.skipped || []).length ? table(x.skipped, [['Line', k => k.line], ['SKU', k => k.sku], ['Barcode', k => k.code], ['Why not', k => k.reason]]) : ''); }
        })), result) : null,
      h('p', { class: 'muted' }, 'Stocked books with no barcode or ISBN: link one so sellers can scan.'),
      table(r.missing || [], [['Title', x => x.title], ['Language', x => x.language], ['SKU', x => x.sku], ['Books in stock', x => n0(x.units), 'num']], { onRow: x => bookDrawer(x.book_id), empty: 'Every stocked book can be scanned' }));
  },
  receive: async () => {
    const godowns = (await locations()).filter(l => l.kind === 'godown');
    const loc = sel(godowns.map(l => [l.id, l.name])), { input: supplier, list: supplierNames } = supplierInput(), invoice = inp(), notes = inp();
    const lines = lineEditor({ qtyLabel: 'Books received', newBook: true });
    const list = h('div', null, spinner());
    const loadList = async () => list.replaceChildren(table(await api('receipts'), [['When', r => fmt(r.created_at)], ['Godown', r => r.location_name], ['Supplier', r => r.supplier], ['Invoice', r => r.invoice_ref], ['Titles', r => r.line_count, 'num'], ['Books', r => n0(r.units), 'num'], ['By', r => r.created_by_username]], { empty: 'No receipts yet' }));
    loadList();
    return h('div', null, panel('New supply into the godown', h('div', { class: 'row' }, field('Godown', loc), field('Supplier', supplier, 'grow'), field('Invoice / DC no.', invoice), field('Notes', notes, 'grow'), supplierNames),
      h('div', { style: 'margin-top:12px' }, lines.el),
      h('div', { class: 'actions' }, btn('Save receipt', async e => {
        const r = await run(e.target, () => mutate('receipts/batch', { locationId: loc.value, supplier: supplier.value.trim() || undefined, invoiceRef: invoice.value.trim() || undefined, notes: notes.value.trim() || undefined, lines: lines.lines().map(l => ({ bookId: l.book.id, quantity: l.qty })) }), r => `Received ${r.units} books`);
        if (r) { lines.clear(); forget('books'); loadList(); }
      }, 'primary'))), panel('Recent receipts', list));
  },
  dispatch: async () => {
    const [dir, stock] = await Promise.all([cached('dir', 'locations/directory'), api('stock')]);
    const src = sel(dir.filter(l => l.kind === 'godown' || isAdmin()).map(l => [l.id, `${l.name} (${l.kind})`]), dir.find(l => l.kind === 'godown')?.id);
    const dst = sel(dir.map(l => [l.id, `${l.name} (${l.kind})`]), dir.find(l => l.kind === 'stall')?.id), notes = inp();
    const have = b => n0(stock.find(s => s.location_id === src.value && s.book_id === b.id)?.quantity || 0);
    const lines = lineEditor({ qtyLabel: 'Send', hint: have });
    return panel('New challan', h('p', { class: 'muted small' }, 'Godown → stall sends stock out; stall → godown is a return; stall → stall needs the admin. The receiving side confirms on the phone (or in Challans).'),
      h('div', { class: 'row' }, field('From', src), field('To', dst), field('Notes', notes, 'grow')), h('div', { style: 'margin-top:12px' }, lines.el),
      h('div', { class: 'actions' }, btn('Create challan', async e => {
        if (src.value === dst.value) return toast('From and To must differ', true);
        const r = await run(e.target, () => mutate('transfers/batch', { sourceId: src.value, destinationId: dst.value, notes: notes.value.trim() || undefined, lines: lines.lines().map(l => ({ bookId: l.book.id, quantity: l.qty })) }), r => `Challan #${r.challanNo} created`);
        if (r) { lines.clear(); forget('books'); transferDrawer(r.id); }
      }, 'primary')));
  },
  challans: async p => {
    const open = p.get('all') !== '1';
    const rows = await api('transfers' + (open ? '?open=true' : ''));
    const by = new Map();
    for (const r of rows) { const t = by.get(r.id) || { ...r, titles: 0, units: 0, received: 0 }; t.titles++; t.units += r.dispatched; t.received += r.received + (r.restored || 0); by.set(r.id, t); }
    return h('div', null, h('div', { class: 'actions', style: 'margin:0 0 12px' }, btn(open ? 'Show closed too' : 'Only open challans', () => (location.hash = `#/inventory?tab=challans${open ? '&all=1' : ''}`), 'ghost')),
      table([...by.values()], [['No.', t => (t.challan_no ? '#' + t.challan_no : '—')], ['When', t => fmt(t.created_at)], ['Kind', t => (t.kind || '').replace('_', ' ')], ['From', t => t.source_name], ['To', t => t.destination_name],
        ['Titles', t => t.titles, 'num'], ['Books', t => n0(t.units), 'num'], ['Received', t => n0(t.received), 'num'], ['', t => (t.closed_at ? pill('closed') : pill('open', 'warn'))]], { onRow: t => transferDrawer(t.id), empty: 'No open challans' }));
  },
  adjust: async p => {
    const locs = await locations(), place = sel([['', 'All places'], ...locs.map(l => [l.id, l.name])], p.get('location') || '');
    const loc = sel(locs.map(l => [l.id, `${l.name} (${l.kind})`])), reason = sel([['damaged', 'Damaged'], ['lost', 'Lost'], ['found', 'Found'], ['correction', 'Correction'], ['other', 'Other']]), notes = inp({ placeholder: 'Required: what happened' });
    const lines = lineEditor({ qtyLabel: '+ / − books', signed: true });
    const list = h('div', null, spinner());
    const loadList = async () => list.replaceChildren(changesTable(await api('adjustments' + (place.value ? '?locationId=' + place.value : ''))));
    place.addEventListener('change', () => run(null, loadList));
    loadList();
    return h('div', null, isAdmin() ? panel('Correct stock (admin)', h('p', { class: 'muted small' }, 'Use a minus number to take books off (damaged, lost) and a plus number to add (found).'),
      h('div', { class: 'row' }, field('Location', loc), field('Reason', reason), field('Notes', notes, 'grow')), h('div', { style: 'margin-top:12px' }, lines.el),
      h('div', { class: 'actions' }, btn('Save adjustment', async e => {
        if (!notes.value.trim()) return toast('Write what happened', true);
        if (await run(e.target, () => mutate('adjustments', { locationId: loc.value, reason: reason.value, notes: notes.value.trim(), lines: lines.lines().map(l => ({ bookId: l.book.id, delta: l.qty })) }), 'Stock corrected')) { lines.clear(); forget('books'); loadList(); }
      }, 'primary'))) : null, panel('Who changed what', field('Place', place), h('div', { style: 'margin-top:12px' }, list)));
  },
  counts: async () => {
    const [locs, rows] = await Promise.all([locations(), api('stock-counts')]);
    const loc = sel(locs.map(l => [l.id, `${l.name} (${l.kind})`])), notes = inp();
    return h('div', null, panel('Start a physical count', h('div', { class: 'row' }, field('Location', loc), field('Notes', notes, 'grow'), btn('Start count', async e => {
      const r = await run(e.target, () => mutate('stock-counts', { locationId: loc.value, notes: notes.value.trim() || undefined }), 'Count started');
      if (r) { countDrawer(r.id); reload(); }
    }, 'primary'))),
    table(rows, [['Started', r => fmt(r.created_at)], ['Location', r => r.location_name], ['Status', r => statusPill(r.status)], ['Counted', r => r.lines_counted, 'num'], ['Differences', r => r.lines_with_difference, 'num'], ['Notes', r => r.notes]], { onRow: r => countDrawer(r.id), empty: 'No counts yet' }));
  },
}) });
function transferDrawer(id) {
  drawerLoad('Challan', async () => {
    const t = await api('transfers/' + id);
    $('drawerTitle').textContent = `Challan #${t.challan_no || ''}`;
    const notes = inp({ placeholder: 'Why some books did not arrive' }), restore = h('input', { type: 'checkbox' });
    const pending = t.lines.reduce((s, l) => s + Number(l.pending), 0), arrived = new Map();
    const done = () => { forget('books'); transferDrawer(id); reload(); };
    return h('div', null, h('dl', { class: 'kv' }, h('dt', null, 'From'), h('dd', null, t.source_name), h('dt', null, 'To'), h('dd', null, t.destination_name), h('dt', null, 'Created'), h('dd', null, `${fmt(t.created_at)} by ${t.created_by_username}`),
      t.notes ? [h('dt', null, 'Notes'), h('dd', null, t.notes)] : null, t.closed_at ? [h('dt', null, 'Closed'), h('dd', null, fmt(t.closed_at) + (t.close_notes ? ' · ' + t.close_notes : ''))] : null),
      panel('Books', table(t.lines, [['Title', l => l.title], ['Language', l => l.language], ['Sent', l => l.dispatched, 'num'], ['Received', l => l.received, 'num'], ['Restored', l => l.restored || '', 'num'], ['Pending', l => (Number(l.pending) ? h('b', { style: 'color:var(--warn)' }, l.pending) : '0'), 'num'],
        !t.closed_at && pending ? ['Arrived now', l => (Number(l.pending) ? (arrived.has(l.bookId) ? arrived : arrived.set(l.bookId, inp({ type: 'number', min: 0, max: l.pending, value: l.pending, style: 'width:80px' }))).get(l.bookId) : null), 'num'] : null].filter(Boolean))),
      !t.closed_at ? panel('Settle', h('div', { class: 'actions' }, pending ? btn(`Receive all ${pending} books`, async e => { if (await run(e.target, () => mutate('transfers/receive-all', { transferId: id }), 'Received')) done(); }, 'primary') : null),
        h('div', { class: 'row', style: 'margin-top:12px' }, field('Report shortage: type what arrived above, and what happened here', notes, 'grow'), isAdmin() ? h('label', { class: 'chk' }, restore, 'Put the missing books back at the source') : null,
          btn('Close challan', async e => { 
            if (!notes.value.trim()) return toast('Explain the shortage', true);
            const got = t.lines.filter(l => arrived.has(l.bookId)).map(l => [l, Number(arrived.get(l.bookId).value)]);
            const wrong = got.find(([l, n]) => !Number.isInteger(n) || n < 0 || n > Number(l.pending));
            if (wrong) return toast(`Check the number for ${wrong[0].title}`, true);
            const short = got.reduce((s, [l, n]) => s + Number(l.pending) - n, 0);
            if (!short) return toast('Nothing is short. Use "Receive all"', true);
            if (!confirm(`Close the challan with ${short} books short?`)) return;
            const ok = await run(e.target, async () => { for (const [l, n] of got) if (n) await mutate('transfers/receive', { transferId: id, bookId: l.bookId, quantity: n }); return mutate('transfers/close', { transferId: id, notes: notes.value.trim(), restoreToSource: restore.checked }); }, 'Challan closed');
            if (ok) done(); else transferDrawer(id);
          }, 'danger'))) : null);
  });
}
function countDrawer(id) {
  drawerLoad('Stock count', async () => {
    const k = await api('stock-counts/' + id);
    $('drawerTitle').textContent = `Count · ${k.location_name}`;
    const lines = lineEditor({ qtyLabel: 'Counted' });
    const open = k.status === 'open';
    const done = () => { forget('books'); countDrawer(id); reload(); };
    return h('div', null, h('p', null, statusPill(k.status), ' started ', fmt(k.created_at), k.notes ? ` · ${k.notes}` : ''),
      open ? panel('Enter counted books', lines.el, h('div', { class: 'actions' }, btn('Save counts', async e => {
        if (await run(e.target, () => mutate('stock-counts/lines', { countId: id, lines: lines.lines().map(l => ({ bookId: l.book.id, countedQty: l.qty })) }), 'Counts saved')) done();
      }, 'primary'))) : null,
      panel('Counted so far', table(k.lines, [['Title', l => l.title], ['Language', l => l.language], ['System', l => l.system_qty, 'num'], ['Counted', l => l.counted_qty, 'num'],
        ['Difference', l => h('b', { style: l.difference ? `color:var(--${l.difference < 0 ? 'bad' : 'ok'})` : '' }, (l.difference > 0 ? '+' : '') + l.difference), 'num'], ['By', l => l.counted_by]], { empty: 'Nothing counted yet' })),
      open ? h('div', { class: 'actions' }, isAdmin() ? btn('Approve: correct stock to the counted numbers', async e => { if (!confirm('Post the differences to stock?')) return; if (await run(e.target, () => mutate('stock-counts/approve', { countId: id }), r => `Adjusted ${r.adjustedLines} titles`)) done(); }, 'primary') : null,
        btn('Cancel count', async e => { if (confirm('Cancel this count?') && await run(e.target, () => mutate('stock-counts/cancel', { countId: id }), 'Cancelled')) done(); }, 'danger')) : null);
  });
}

// ===================== Staff =====================
// staff/update rewrites the whole profile, so every field is sent back (snake_case row → camelCase body).
const PROFILE = [['full_name', 'fullName', 'Full name'], ['mobile', 'mobile', 'Mobile'], ['alt_mobile', 'altMobile', 'Other mobile'], ['date_of_birth', 'dateOfBirth', 'Date of birth', 'date'],
  ['blood_group', 'bloodGroup', 'Blood group', ['A+', 'A-', 'B+', 'B-', 'AB+', 'AB-', 'O+', 'O-']], ['marital_status', 'maritalStatus', 'Marital status', ['Single', 'Married', 'Widowed', 'Divorced', 'Separated']], ['dependents_count', 'dependentsCount', 'Dependents', 'number'],
  ['present_address', 'presentAddress', 'Address', 'area'], ['qualification', 'qualification', 'Qualification'], ['year_of_passing', 'yearOfPassing', 'Year of passing', 'number'], ['university', 'university', 'University'],
  ['grade', 'grade', 'Grade'], ['percentage', 'percentage', 'Percentage', 'number'], ['specialization', 'specialization', 'Specialisation'], ['previous_company', 'previousCompany', 'Previous company'],
  ['previous_designation', 'previousDesignation', 'Previous designation'], ['work_experience', 'workExperience', 'Work experience'], ['date_of_resign', 'dateOfResign', 'Date of leaving', 'date'],
  ['two_wheeler', 'twoWheeler', 'Has a two-wheeler', 'bool'], ['date_of_joining', 'dateOfJoining', 'Date of joining', 'date']];
// Optional everywhere except the name and mobile. A list of values is a suggestion: anything else can be typed.
const REQUIRED = new Set(['full_name', 'mobile']);
const star = (label, req) => label + (req ? ' *' : ' (optional)');
function choice(values, value) {
  const id = 'dl' + uuid(), input = inp({ list: id, value, placeholder: 'choose or type' });
  return { input, node: h('span', null, input, h('datalist', { id }, values.map(v => h('option', { value: v })))) };
}
function profileInputs(row = {}) {
  const els = {};
  const nodes = {};
  for (const [snake, , , type] of PROFILE) {
    const v = row[snake];
    if (Array.isArray(type)) { const c = choice(type, v ?? ''); els[snake] = c.input; nodes[snake] = c.node; continue; }
    els[snake] = type === 'bool' ? h('input', { type: 'checkbox', checked: !!v }) : type === 'area' ? h('textarea', { rows: 2, value: v ?? '' }) : inp({ type: type === 'date' ? 'date' : type === 'number' ? 'number' : 'text', value: v ?? '' });
  }
  const values = () => Object.fromEntries(PROFILE.map(([snake, camel, , type]) => {
    const e = els[snake];
    if (type === 'bool') return [camel, e.checked];
    const v = e.value.trim();
    return [camel, v === '' ? null : type === 'number' ? Number(v) : v];
  }));
  const node = h('div', null, h('div', { class: 'cols3' }, PROFILE.filter(p => p[3] !== 'bool').map(([snake, , label, type]) => field(star(label, REQUIRED.has(snake)), nodes[snake] || els[snake], type === 'area' ? 'grow' : null))),
    h('div', { class: 'actions' }, PROFILE.filter(p => p[3] === 'bool').map(([snake, , label]) => h('label', { class: 'chk' }, els[snake], label))));
  return { node, values };
}
// Documents and the one "Verified and locked" switch per person.
const MAX_PDF = 2e6;
/** Round photo. With [onFile] a click chooses a new one. [src] is a path of the API or a data URL. */
function photoCircle(name, src, onFile, small) {
  const initials = String(name || '?').trim().split(/\s+/).slice(0, 2).map(w => w[0]?.toUpperCase() || '').join('') || '?';
  const face = () => h('span', null, initials);
  const pic = !src ? face() : src.startsWith('data:') ? h('img', { src, alt: 'Photo' }) : authImg(src, 'Photo');
  if (!onFile) return h('span', { class: 'face' + (small ? ' sm' : '') }, pic);
  const file = h('input', { type: 'file', accept: 'image/*', hidden: true });
  file.addEventListener('change', () => { const f = file.files[0]; file.value = ''; if (f) run(null, async () => onFile(await fileToJpeg(f, 1000), f.name)); });
  return h('span', null, h('button', { type: 'button', class: 'face', title: src ? 'Change photo' : 'Add photo', 'aria-label': src ? 'Change photo' : 'Add photo', onclick: () => file.click() }, pic, h('em', null, src ? 'Change' : 'Add photo')), file);
}
const DOC_KINDS = [['photo', 'Photo', true], ['aadhaar', 'Aadhaar', true], ['bank_passbook', 'Bank passbook', true], ['resume', 'Resume'], ['certificate', 'Certificates'], ['experience', 'Experience letters'], ['reference_aadhaar', 'Reference Aadhaar'], ['other', 'Other']];
const fileToB64 = file => new Promise((ok, no) => { const r = new FileReader(); r.onload = () => ok(String(r.result)); r.onerror = () => no(new Error('Could not read the file')); r.readAsDataURL(file); });
async function openDoc(id, base = 'staff/documents/') {
  const w = window.open('', '_blank'); // opened now, so the browser does not block it as a pop-up
  try { const u = URL.createObjectURL(await api(base + id, undefined, { blob: true })); if (w) w.location = u; setTimeout(() => URL.revokeObjectURL(u), 60000); }
  catch (e) { w?.close(); throw e; }
}
function docsPanel(p, staffId, after, mine) {
  const missing = DOC_KINDS.filter(([k, , need]) => need && !p.documents.some(d => d.kind === k)).map(([, l]) => l);
  const lock = h('input', { type: 'checkbox', checked: p.verified });
  lock.addEventListener('change', async () => {
    const on = lock.checked;
    if (on && missing.length && !confirm(`Not uploaded yet: ${missing.join(', ')}. Verify and lock anyway?`)) { lock.checked = false; return; }
    if (await run(lock, () => mutate('staff/verify', { staffId, verified: on }), on ? 'Verified and locked' : 'Unlocked: the staff member can change it again')) after(); else lock.checked = !on;
  });
  return panel('Documents', mine ? null : h('label', { class: 'chk' }, lock, 'Verified and locked'),
    h('p', { class: 'muted small' }, mine ? (p.verified ? 'Your papers are checked and locked.' : 'Upload clear photos or PDFs. The admin checks them.') : p.verified ? `Verified${p.verifiedBy ? ' by ' + p.verifiedBy : ''} on ${fmt(p.verifiedAt)}. Name, birth date, mobile, education, work history, references and all documents are locked for the staff member.` : 'Check the details and papers, then switch this on.'),
    table(DOC_KINDS, [['Document', ([, l, need]) => l + (need ? ' *' : ' (optional)')],
      ['Files', ([k]) => { const ds = p.documents.filter(d => d.kind === k); return ds.length ? h('div', { class: 'actions' }, ds.map(d => h('span', null, btn(d.file_name || 'Open', e => run(e.target, () => openDoc(d.id)), 'ghost sm'),
        p.verified ? null : btn('Remove', async e => { if (confirm('Delete this file?') && await run(e.target, () => mutate('staff/documents/remove', { documentId: d.id }), 'Removed')) after(); }, 'danger sm')))) : null; }],
      ['', ([k]) => {
        if (p.verified) return null;
        const file = h('input', { type: 'file', accept: k === 'photo' ? 'image/*' : 'image/*,application/pdf', hidden: true });
        file.addEventListener('change', async () => {
          const f = file.files[0]; if (!f) return;
          if (await run(null, async () => {
            if (f.type === 'application/pdf' && f.size > MAX_PDF) throw new Error('The PDF is too large (2 MB at most)');
            return mutate('staff/documents', { staffId, kind: k, name: f.name, file: f.type === 'application/pdf' ? await fileToB64(f) : await fileToJpeg(f, 1800) });
          }, 'Uploaded')) after();
        });
        return h('span', null, btn('Upload', () => file.click(), 'ghost sm'), file);
      }]]));
}
const roleOptions = [['seller', 'Seller'], ['stall_manager', 'Stall in-charge (sells too)'], ['allocation_manager', 'Stall manager (only allocates)'], ['godown_manager', 'Godown manager'], ['auditor', 'Auditor'], ['bbt_admin', 'BBT admin (buying)']];
const REG_LINK = 'https://brihatmridangavidyalaya.com/staff_registration';
const registrations = () => cached('registrations', 'registrations', 20000);
route('staff', { label: 'Staff', title: 'Staff Directory', roles: ['super_admin', 'auditor', 'allocation_manager'], render: async params => {
  if (S.me.role === 'allocation_manager') return allocatorStaff();
  if (!isAdmin()) return staffPage();
  const waiting = (await registrations().catch(() => [])).length;
  badge('staff', waiting);
  return tabbed(params, [['staff', 'Staff'], ['approvals', 'Pending approvals' + (waiting ? ` (${waiting})` : '')]], { staff: staffPage, approvals: approvalsPage });
} });
async function staffPage() {
  const rows = await staffList();
  const q = inp({ placeholder: 'Search name, username or mobile' }), role = sel([['', 'All roles'], ...roleOptions]), act = sel([['1', 'Active'], ['0', 'Left / switched off'], ['', 'Everyone']], '1'), out = h('div');
  const draw = () => {
    const s = q.value.trim().toLowerCase();
    const list = rows.filter(r => r.role !== 'super_admin' && r.username !== 'online_shop' && (!role.value || r.role === role.value) && (act.value === '' || String(+r.active) === act.value)
      && (!s || [r.full_name, r.username, r.mobile].some(x => String(x || '').toLowerCase().includes(s))));
    out.replaceChildren(table(list, [['', r => photoCircle(r.full_name || r.username, isAdmin() && r.photo_id ? 'staff/documents/' + r.photo_id : null, null, true)], ['Name', r => h('b', null, r.full_name || r.username)], ['Username', r => r.username], ['Role', r => ROLES[r.role] || r.role],
      ['Mobile', r => r.mobile], ['', r => (r.active ? null : pill('switched off', 'bad'))]], { onRow: r => staffDrawer(r.id), empty: 'No staff match' }));
  };
  for (const e of [q, role, act]) e.addEventListener('input', draw);
  draw();
  return h('div', null, panel(null, h('div', { class: 'row' }, h('div', { class: 'grow' }, q), role, act, isAdmin() ? btn('+ Add staff', newStaffDrawer, 'primary') : null, isAdmin() ? btn('Bulk add', bulkStaffDrawer, 'ghost') : null)), out);
}
async function approvalsPage() {
  forget('registrations');
  const rows = await registrations();
  badge('staff', rows.length);
  return h('div', null,
    panel('Registration page', h('p', { class: 'muted' }, 'Send this link to people who want to join. They fill their details and papers there, and the form comes here.'),
      h('div', { class: 'actions' }, h('a', { href: REG_LINK, target: '_blank', rel: 'noopener' }, REG_LINK.slice(8)), btn('Copy link', e => run(e.target, () => navigator.clipboard.writeText(REG_LINK), 'Link copied'), 'ghost sm'))),
    table(rows, [['', r => photoCircle(r.full_name, r.photo_id ? 'registrations/documents/' + r.photo_id : null, null, true)], ['Name', r => h('b', null, r.full_name)], ['Mobile', r => r.mobile], ['Sent', r => fmt(r.submitted_at)]],
      { onRow: r => registrationDrawer(r.id), empty: 'No one is waiting for approval' }));
}
function registrationDrawer(id) {
  drawerLoad('Registration', async () => {
    const d = await api('registrations/' + id), p = d.profile, photo = d.documents.find(x => x.kind === 'photo');
    $('drawerTitle').textContent = p.full_name;
    const username = inp({ value: d.suggestedUsername, autocomplete: 'off' }), role = sel(roleOptions), reason = inp({ placeholder: 'like: Aadhaar photo is not clear', maxlength: 300 });
    const finish = () => { forget('registrations', 'staff'); closeDrawer(); reload(); };
    const val = ([snake, , , type]) => { const v = p[snake]; return type === 'bool' ? (v ? 'Yes' : 'No') : v == null || v === '' ? null : type === 'date' ? fmtDay(v) : String(v); };
    const rows = PROFILE.map(f => [f[2], val(f)]).filter(x => x[1]);
    p.references.forEach((r, i) => rows.push([`Reference ${i + 1}`, [r.name, r.relation, r.mobile, r.profession, r.address].filter(Boolean).join(' · ')]));
    return h('div', null,
      h('div', { class: 'who' }, photoCircle(p.full_name, photo ? 'registrations/documents/' + photo.id : null), h('div', null, h('b', null, p.full_name), h('div', { class: 'muted' }, `${p.mobile} · sent ${fmt(d.submittedAt)}`), h('div', { class: 'small' }, 'Mobile confirmed with a WhatsApp code'))),
      d.sameName.length ? h('p', { class: 'warnBox' }, `Check first: an account with this name already exists (${d.sameName.map(x => '@' + x.username + (x.active ? '' : ', switched off')).join('; ')}).`) : null,
      panel('Details', table(rows, [['', r => h('span', { class: 'muted' }, r[0])], ['', r => r[1]]])),
      panel('Papers', table(DOC_KINDS.filter(([k]) => d.documents.some(x => x.kind === k)), [['Document', x => x[1]], ['Files', ([k]) => h('div', { class: 'actions' }, d.documents.filter(x => x.kind === k).map(x => btn(x.file_name || 'Open', e => run(e.target, () => openDoc(x.id, 'registrations/documents/')), 'ghost sm')))]])),
      panel('Approve', h('div', { class: 'cols3' }, field('Username *', username), field('Role *', role)), h('p', { class: 'muted small' }, 'They log in with this username and the password they chose, or with a WhatsApp code. The details are saved as verified and locked.'),
        h('div', { class: 'actions' }, btn('Approve and create account', async e => {
          const r = await run(e.target, () => mutate('registrations/approve', { registrationId: id, username: username.value.trim(), role: role.value }));
          if (!r) return;
          toast(r.messageSent ? `${r.name} (username ${r.username}) is approved and was told on WhatsApp` : `${r.name} is approved, but the WhatsApp message was not sent. Please tell them: username ${r.username}`, !r.messageSent);
          finish();
        }, 'primary'))),
      panel('Or decline', h('p', { class: 'muted small' }, 'Their details and papers are deleted. They see your reason if they open the page again, and can send a new form. No WhatsApp message goes out.'),
        h('div', { class: 'row' }, h('div', { class: 'grow' }, field('Reason (optional)', reason)), btn('Decline', async e => {
          if (!confirm(`Decline ${p.full_name}? Their details and papers are deleted.`)) return;
          if (await run(e.target, () => mutate('registrations/decline', { registrationId: id, reason: reason.value.trim() || undefined }), 'Declined')) finish();
        }, 'danger'))));
  });
}
function bulkStaffDrawer() {
  const paste = h('textarea', { rows: 9, placeholder: 'ravi_k, a password, seller, Ravi Kumar, , GT;SPL' }), result = h('div');
  openDrawer('Bulk add staff', panel('Paste from a spreadsheet', h('p', { class: 'muted small' }, 'One person per line: username, password, role, full name, employee code, stalls (separate stalls with ;). Roles: ' + roleOptions.map(r => r[0]).join(', ') + '. If one line is wrong, nobody is created.'),
    h('div', { class: 'wide' }, paste), h('div', { class: 'actions' }, btn('Check and create', async e => {
      const rows = paste.value.split('\n').filter(l => l.trim()).map(l => (l.includes('\t') ? l.split('\t') : l.split(',')).map(c => c.trim())).map(c => ({ username: c[0] || '', password: c[1] || '', role: c[2] || '', displayName: c[3] || '', employeeCode: c[4] || '', locations: c[5] || '' }));
      if (!rows.length) return toast('Paste at least one line', true);
      const r = await run(e.target, () => mutate('staff/import', { rows }));
      if (!r) return;
      if (r.ok) { paste.value = ''; forget('staff'); toast(`Created ${r.created.length} staff`); closeDrawer(true); reload(); return; }
      result.replaceChildren(h('p', { class: 'warnBox' }, 'Nothing was created. Fix these lines and try again:'), table(r.errors, [['Line', x => x.line], ['Username', x => x.username], ['Problem', x => x.reason]]));
    }, 'primary')), result));
}
async function newStaffDrawer() {
  const f = { username: inp({ autocomplete: 'off' }), password: inp({ type: 'password', autocomplete: 'new-password', placeholder: '8 or more characters' }), role: sel(roleOptions), rate: inp({ inputmode: 'decimal', placeholder: 'blank = default' }), salary: inp({ inputmode: 'decimal', placeholder: 'blank = default' }) };
  const prof = profileInputs(), face = h('div', { class: 'center' });
  let photo = null;
  const drawFace = () => face.replaceChildren(photoCircle('+', photo?.file, (file, name) => { photo = { file, name }; drawFace(); }));
  drawFace();
  openDrawer('Add staff', face, panel('Login', h('div', { class: 'cols3' }, field('Username *', f.username), field('Password *', f.password), field('Role *', f.role))),
    panel('Details', prof.node), panel('Pay (optional)', h('div', { class: 'cols3' }, field('Monthly salary ₹', f.salary), field('Incentive %', f.rate))),
    h('div', { class: 'actions' }, btn('Create staff', async e => {
      let photoFailed = false;
      const r = await run(e.target, async () => {
        const p = prof.values();
        if (!f.username.value.trim()) throw new Error('Username is required');
        if (f.password.value.length < 8) throw new Error('Password must be 8 or more characters');
        if (!p.fullName) throw new Error('Full name is required');
        if (!p.mobile) throw new Error('Mobile number is required');
        const s = await api('staff', { username: f.username.value.trim(), password: f.password.value, role: f.role.value, locationIds: [], incentiveRateBps: f.rate.value.trim() ? Math.round(Number(f.rate.value) * 100) : undefined, ...p });
        // The account exists from here on: a failed photo must not send the admin back to create it again.
        if (photo) await mutate('staff/documents', { staffId: s.id, kind: 'photo', ...photo }).catch(() => { photoFailed = true; });
        if (f.salary.value.trim()) await mutate('staff/pay', { staffId: s.id, monthlySalaryPaise: toPaise(f.salary.value) });
        return s;
      }, () => (photoFailed ? 'Staff created, but the photo was not uploaded' : 'Staff created'));
      if (r) { forget('staff'); staffDrawer(r.id); reload(); }
    }, 'primary')));
}
/** One bar per day; hover or tap shows the day and the amount. */
function dayBars(rows) {
  const max = Math.max(1, ...rows.map(r => r.salesPaise));
  return h('div', null, h('div', { class: 'bars' }, rows.map(r => h('i', { title: `${fmtDay(r.day)}: ${rs(r.salesPaise)}, ${r.sales} bills`, class: r.salesPaise ? null : 'none', style: `height:${Math.max(3, (r.salesPaise / max) * 100)}%` }))),
    h('p', { class: 'muted small' }, `${fmtDay(rows[0].day)} to ${fmtDay(rows[rows.length - 1].day)} · ${rs(rows.reduce((s, r) => s + r.salesPaise, 0))} · best day ${rs(max)}`));
}
function staffDrawer(id, days = 30) {
  drawerLoad('Staff', async () => {
    forget('staff');
    const [rows, hist, pay, papers] = await Promise.all([staffList(), api(`staff/${id}/history?days=${days}`), api(`payroll/staff/${id}`).catch(() => null), isAdmin() ? api(`staff/${id}/profile`) : null]);
    const r = rows.find(x => x.id === id);
    if (!r) throw new Error('Unknown staff');
    $('drawerTitle').textContent = r.full_name || r.username;
    const after = () => { forget('staff'); staffDrawer(id, days); reload(); };
    const a = hist.attendance, inc = hist.incentives;
    const admin = isAdmin();
    const f = { role: sel(roleOptions, r.role), password: inp({ type: 'password', autocomplete: 'new-password', placeholder: 'leave blank to keep' }) };
    const prof = profileInputs(r), photo = papers?.documents.find(d => d.kind === 'photo');
    const setPhoto = async (file, name) => { if (papers.verified) throw new Error('Switch off "Verified and locked" first, then change the photo'); await mutate('staff/documents', { staffId: id, kind: 'photo', name, file }); toast('Photo saved'); after(); };
    const salary = inp({ inputmode: 'decimal', value: pay?.salaryCustom ? pay.salaryPaise / 100 : '', placeholder: pay ? `default ${rs(pay.salaryPaise)}` : '' });
    const rate = inp({ inputmode: 'decimal', value: r.incentive_rate_bps != null ? r.incentive_rate_bps / 100 : '', placeholder: 'blank = default' });
    return h('div', null,
      h('div', { class: 'who' }, photoCircle(r.full_name || r.username, photo ? 'staff/documents/' + photo.id : null, admin ? setPhoto : null),
        h('div', null, h('b', null, r.full_name || r.username), h('div', { class: 'muted' }, `@${r.username}`, r.mobile ? ` · ${r.mobile}` : ''), pill(ROLES[r.role] || r.role, 'gold'), ' ', r.active ? pill('active', 'ok') : pill('switched off', 'bad'))),
      h('div', { class: 'kpis' }, kpi('Days worked', a.daysWorked, `${a.shiftsAttended} shifts`), kpi('Attendance', a.attendancePct == null ? '—' : a.attendancePct + '%', `${a.shiftsNotOpened} missed`, a.shiftsNotOpened ? 'alert' : ''),
        kpi('Hours', a.hoursWorked), kpi('Sales (all time)', rs(hist.sales.netPaise), `${hist.sales.count} bills · ${hist.sales.books} books`, 'good'), kpi('Incentive earned', rs(inc.earnedPaise), `${rs(inc.pendingPaise)} not approved`),
        pay ? kpi('This month', rs(pay.totalPaise), `salary ${rs(pay.salaryPaise)} + incentive ${rs(pay.incentivePaise)}`) : null),
      h('div', { class: 'actions', style: 'margin:0 0 12px' }, btn('Report to print or share', () => staffReportDrawer(id, istDay(1 - days), istDay()), 'ghost')),
      h('div', { class: 'tabs' }, [7, 30, 90].map(n => h('button', { type: 'button', class: n === days ? 'on' : null, onclick: () => staffDrawer(id, n) }, `${n} days`))),
      hist.daily?.some(x => x.salesPaise) ? panel(`Sales, last ${days} days`, dayBars(hist.daily)) : null,
      hist.stalls?.length ? panel('Stalls worked', table(hist.stalls, [['Stall', x => x.name], ['Shifts', x => x.shifts, 'num'], ['Last day', x => fmtDay(x.lastDay)]])) : null,
      hist.upcoming?.length ? panel('Coming up', table(hist.upcoming, [['Day', x => fmtDay(x.day)], ['Stall', x => x.locationName], ['Time', x => `${time(x.startsAt)} – ${time(x.endsAt)}`]])) : null,
      panel('Recent shifts', table(hist.recentShifts, [['Day', s => fmtDay(s.day)], ['Stall', s => s.locationName], ['Status', s => statusPill(s.status)], ['In', s => time(s.checkinAt)], ['Out', s => time(s.checkoutAt)],
        ['Attended', s => (s.attended ? '✓' : s.autoClosed ? pill('not closed', 'warn') : '')], ['Incentive', s => (s.incentivePaise == null ? '' : rs(s.incentivePaise)), 'num']], { empty: 'No shifts yet' })),
      admin ? panel('Login and role', h('div', { class: 'cols3' }, field('Role', f.role), field('New password', f.password))) : null,
      S.me.realRole === 'super_admin' && ['godown_manager', 'bbt_admin'].includes(r.role) ? panel('Full access', h('p', { class: 'muted' }, r.full_access ? 'On: sees and does everything the super admin can.' : `Off: only the ${ROLES[r.role]} sections.`), h('div', { class: 'actions' }, btn(r.full_access ? 'Switch off full access' : 'Give full access', async e => {
        if (await run(e.target, () => mutate('staff/full-access', { staffId: id, fullAccess: !r.full_access }), 'Saved')) after();
      }, r.full_access ? 'danger' : 'primary'))) : null,
      admin ? docsPanel(papers, id, after) : null,
      admin ? panel('Profile', prof.node, h('div', { class: 'actions' }, btn('Save staff', async e => {
        if (f.password.value && f.password.value.length < 8) return toast('Password must be 8 or more characters', true);
        if (await run(e.target, () => mutate('staff/update', { staffId: id, role: f.role.value, employeeCode: r.employee_code || null, password: f.password.value || undefined, locationIds: r.location_ids, references: r.references, ...prof.values() }), 'Staff saved')) after();
      }, 'primary'))) : null,
      admin ? panel('Pay', h('div', { class: 'row' }, field('Monthly salary (₹)', salary), field('Incentive % (blank = default)', rate), btn('Save pay', async e => {
        if (await run(e.target, () => mutate('staff/pay', { staffId: id, monthlySalaryPaise: salary.value.trim() ? toPaise(salary.value) : null, incentiveRateBps: rate.value.trim() ? Math.round(Number(rate.value) * 100) : null }), 'Pay saved')) after();
      }))) : null,
      admin ? h('div', { class: 'actions' }, btn(r.active ? 'Switch off (left the job)' : 'Switch back on', async e => {
        if (r.active && !confirm(`Switch off ${r.full_name || r.username}? They can no longer sign in.`)) return;
        if (await run(e.target, () => mutate('staff/active', { staffId: id, active: !r.active }), 'Updated')) after();
      }, r.active ? 'danger' : 'ghost')) : null);
  });
}

// ===================== Stalls =====================
route('stalls', { label: 'Stalls', title: 'Stalls & places', roles: ['super_admin', 'auditor'], render: async () => {
  forget('locations');
  const [locs, ov, qrs, staff] = await Promise.all([locations(), api('admin/overview'), api('payment-qr-codes'), staffList()]);
  const name = inp({ placeholder: 'Name' }), kind = sel([['stall', 'Stall'], ['godown', 'Godown']]);
  return h('div', null,
    isAdmin() ? panel('Add a stall or godown', h('div', { class: 'row' }, field('Name', name, 'grow'), field('Kind', kind), btn('Add', async e => {
      if (await run(e.target, () => api('locations', { name: name.value.trim(), kind: kind.value }), 'Added')) { forget('locations', 'dir'); reload(); }
    }, 'primary'))) : null,
    table(locs, [['Name', l => h('b', null, l.name)], ['Kind', l => l.kind], ['Books', l => n0(ov.stalls.find(s => s.id === l.id)?.qty ?? (l.kind === 'godown' ? '' : 0)), 'num'],
      ['Staff', l => staff.filter(s => s.active && s.location_ids.includes(l.id)).map(s => s.full_name || s.username).join(', ')],
      ['GPS pin', l => (l.kind === 'stall' ? (l.latitude != null ? pill(`pinned · ${l.geofence_m || 150} m`, 'ok') : pill('not pinned', 'warn')) : '')],
      ['Offline QR', l => (l.kind === 'stall' ? (qrs.some(q => q.location_id === l.id && q.image_id) ? pill('added', 'ok') : pill('no QR', 'warn')) : '')]], { onRow: l => stallDrawer(l, qrs) }));
} });
/** The stall's own UPI QR picture: sellers show it for an Offline payment. One per stall. */
function stallQrPanel(l, qrs, after) {
  const has = qrs.find(q => q.location_id === l.id && q.image_id), numbers = qrs.filter(q => q.location_id === l.id && !q.qr_identifier.startsWith('STALL-')).map(q => q.qr_identifier);
  const file = h('input', { type: 'file', accept: 'image/*', style: 'display:none' }), out = h('div');
  const show = (img, ...more) => out.replaceChildren(h('div', { class: 'qrShot' }, img), ...more);
  const save = async (b, photo, text) => { if (await run(b, () => mutate('locations/qr', { locationId: l.id, photo }), text)) after(); };
  const now = () => (has ? show(authImg('locations/qr/' + has.image_id, 'QR of ' + l.name)) : out.replaceChildren(h('p', { class: 'muted' }, 'No QR picture yet. Without it the seller cannot take an Offline payment at this stall.')));
  file.addEventListener('change', async () => {
    if (!file.files[0]) return;
    let photo;
    try { photo = await fileToJpeg(file.files[0], 1200); } catch { return toast('Could not open that picture', true); }
    file.value = '';
    show(h('img', { src: photo, alt: 'New QR' }), h('p', null, `Is this the right QR for ${l.name}? Customers' money goes to this account.`),
      h('div', { class: 'actions' }, btn('Save QR', e => save(e.target, photo, 'QR saved for ' + l.name), 'primary'), btn('Cancel', now, 'ghost')));
  });
  now();
  return panel('QR for Offline payment', numbers.length ? h('p', { class: 'muted small' }, 'QR number: ' + numbers.join(', ')) : null, out,
    isAdmin() ? h('div', { class: 'actions' }, btn(has ? 'Choose another picture' : 'Upload the QR picture', () => file.click(), 'ghost'), has ? btn('Remove', e => { if (confirm(`Take the QR off ${l.name}?`)) save(e.target, null, 'QR removed'); }, 'danger') : null, file) : null);
}
/** How a bill was paid, from a list row. */
const payLabel = r => { const upi = r.offline_qr ? 'Offline QR' : 'Online'; return { upi, mixed: 'Cash + ' + upi, emi: 'EMI', cash: 'Cash' }[r.payment_method] || r.payment_method; };
const upiSplit = (upi, offline) => (offline ? `Online ${rs(upi - offline)} · Offline QR ${rs(offline)}` : null);
function stallDrawer(l, qrs) {
  const name = inp({ value: l.name }), radius = inp({ type: 'number', value: l.geofence_m || 150, style: 'width:100px' });
  const after = () => { forget('locations', 'dir'); closeDrawer(); reload(); };
  openDrawer(l.name,
    isAdmin() ? panel('Name', h('div', { class: 'row' }, h('div', { class: 'grow' }, name), btn('Rename', async e => { if (await run(e.target, () => mutate('locations/rename', { locationId: l.id, name: name.value.trim() }), 'Renamed')) after(); }))) : null,
    l.kind === 'stall' && isAdmin() ? panel('Attendance GPS pin', h('p', { class: 'muted small' }, 'Stand at the stall with this phone or laptop and press the button. Staff must be within the radius to open their shift.'),
      l.latitude != null ? h('p', null, `Pinned at ${Number(l.latitude).toFixed(5)}, ${Number(l.longitude).toFixed(5)} `, h('a', { href: `https://maps.google.com/?q=${l.latitude},${l.longitude}`, target: '_blank', rel: 'noopener' }, 'map ↗')) : null,
      h('div', { class: 'row' }, field('Radius (m)', radius), btn('Pin to where I am now', e => {
        if (!navigator.geolocation) return toast('This browser cannot read GPS', true);
        e.target.disabled = true;
        navigator.geolocation.getCurrentPosition(async p => {
          await run(e.target, () => api('locations/pin', { locationId: l.id, latitude: p.coords.latitude, longitude: p.coords.longitude, accuracyM: p.coords.accuracy, radiusM: Number(radius.value), deviceTime: new Date().toISOString() }), `Pinned (±${Math.round(p.coords.accuracy)} m)`);
          after();
        }, err => { e.target.disabled = false; toast(err.message || 'Could not read location', true); }, { enableHighAccuracy: true, timeout: 20000 });
      }, 'primary'))) : null,
    l.kind === 'stall' ? stallQrPanel(l, qrs, after) : null,
    isAdmin() ? h('div', { class: 'actions' }, btn('Switch off this location', async e => { if (confirm(`Switch off ${l.name}? It disappears from lists.`) && await run(e.target, () => mutate('locations/active', { locationId: l.id, active: false }), 'Switched off')) after(); }, 'danger')) : null);
}

// ===================== Payroll =====================
function payslipDrawer(x, r) {
  openDrawer(x.name, h('p', null, pill(ROLES[x.role] || x.role, 'gold'), ' ', r.generated ? pill('payslip', 'info') : pill(r.month === r.currentMonth ? 'so far this month' : 'not generated', 'warn'), ' ', x.paidAt ? pill('paid ' + fmtDay(x.paidAt), 'ok') : null),
    panel(r.month, h('dl', { class: 'kv' }, ...[['Days present', x.daysPresent], ['Sales credit', rs(x.creditPaise)], ['Monthly target', rs(x.thresholdPaise ?? r.settings.thresholdPaise)], ['Above the target', x.excessPaise == null ? null : rs(x.excessPaise)], ['Incentive rate', x.rateBps == null ? null : x.rateBps / 100 + '%'], ['Salary', rs(x.salaryPaise)], ['Incentive', rs(x.incentivePaise)]].filter(([, v]) => v != null).flatMap(([k, v]) => [h('dt', null, k), h('dd', null, v)]), h('dt', null, h('b', null, 'Total')), h('dd', null, h('b', null, rs(x.totalPaise))))),
    h('div', { class: 'actions' }, btn('Open staff page', () => staffDrawer(x.staffId), 'ghost')));
}
route('payroll', { label: 'Payroll', roles: ['super_admin', 'auditor'], render: async params => {
  const month = params.get('month') || istMonth();
  const r = await api('payroll?month=' + month);
  const m = inp({ type: 'month', value: month, max: r.currentMonth });
  m.addEventListener('change', () => (location.hash = '#/payroll?month=' + m.value));
  const st = r.settings, admin = isAdmin();
  const set = { salary: inp({ value: st.defaultSalaryPaise / 100 }), rate: inp({ value: st.defaultIncentiveBps / 100 }), threshold: inp({ value: st.thresholdPaise / 100 }), divisor: inp({ type: 'number', value: st.creditDivisor }) };
  const ticks = new Map();
  return h('div', null,
    panel(null, h('div', { class: 'row' }, field('Month', m), r.generated ? pill(`payslips made ${fmtDay(r.generated.at)}${r.generated.auto ? ' (auto)' : ''}`, 'ok') : pill(month === r.currentMonth ? 'live preview' : 'not generated', 'warn'),
      admin && r.canGenerate ? btn(r.generated ? 'Regenerate unpaid payslips' : 'Generate payslips', async e => { if (confirm(`${r.generated ? 'Make the unpaid payslips again' : 'Generate payslips'} for ${month}?`) && await run(e.target, () => mutate('payroll/generate', { month }), 'Payslips generated')) reload(); }, 'primary') : null,
      admin && r.generated ? btn('Mark ticked as paid', async e => { const ids = [...ticks].filter(([, b]) => b.checked).map(([k]) => k); if (!ids.length) return toast('Tick staff first', true); if (await run(e.target, () => mutate('payroll/paid', { month, staffIds: ids, paid: true }), 'Marked paid')) reload(); }, 'dark') : null)),
    h('div', { class: 'kpis' }, kpi('Staff', r.totals.staff), kpi('Salaries', rs(r.totals.salaryPaise)), kpi('Incentives', rs(r.totals.incentivePaise), `${r.totals.eligible} earned one`, 'good'), kpi('Total to pay', rs(r.totals.totalPaise)), kpi('Paid', `${r.totals.paid} / ${r.totals.staff}`)),
    table(r.rows, [r.generated && admin ? ['', x => { if (x.paidAt) return btn('Mark unpaid', async e => { e.stopPropagation(); if (confirm(`Mark ${x.name} as not paid?`) && await run(e.target, () => mutate('payroll/paid', { month, staffIds: [x.staffId], paid: false }), 'Marked unpaid')) reload(); }, 'ghost sm'); const b = h('input', { type: 'checkbox', onclick: e => e.stopPropagation() }); ticks.set(x.staffId, b); return b; }] : null,
      ['Name', x => h('b', null, x.name)], ['Role', x => ROLES[x.role] || x.role], ['Days', x => x.daysPresent, 'num'], ['Sales credit', x => rs(x.creditPaise), 'num'], ['Salary', x => rs(x.salaryPaise), 'num'],
      ['Incentive', x => rs(x.incentivePaise), 'num'], ['Total', x => h('b', null, rs(x.totalPaise)), 'num'], ['', x => (x.paidAt ? pill('paid', 'ok') : null)]].filter(Boolean), { onRow: x => payslipDrawer(x, r) }),
    admin ? panel('Payroll rules', h('div', { class: 'row' }, field('Default salary (₹)', set.salary), field('Default incentive %', set.rate), field('Monthly sales target (₹)', set.threshold), field('Credit divisor', set.divisor),
      btn('Save rules', async e => { if (await run(e.target, () => mutate('payroll/settings', { defaultSalaryPaise: toPaise(set.salary.value, true), defaultIncentiveBps: Math.round(Number(set.rate.value) * 100), thresholdPaise: toPaise(set.threshold.value, true), creditDivisor: Number(set.divisor.value) }), 'Rules saved')) reload(); })),
      h('p', { class: 'muted small' }, 'Incentive is paid on sales credit above the monthly target. Credit = shift sales ÷ credit divisor.')) : null);
} });

// ===================== App errors (Reports) and server health =====================
async function appErrors() {
  const [health, errs] = await Promise.all([api('health'), api('client-errors').catch(() => [])]);
  const list = errs.groups || [];
  return h('div', null, h('div', { class: 'kpis' }, kpi('Server', health.status, health.environment, 'good'), kpi('Database', health.database), kpi('Migration', health.migration), kpi('Payments', health.razorpay, null, health.razorpay === 'live' ? 'good' : 'alert'),
    kpi('App errors (7 days)', n0(errs.total), `${n0(errs.crashes)} crashes`, errs.crashes ? 'alert' : '')),
    panel('Android app crashes and errors, last 7 days', table(list, [['Last seen', x => fmt(x.last_seen)], ['Kind', x => (x.kind === 'crash' ? pill('crash', 'bad') : pill('error', 'warn'))], ['Times', x => x.count, 'num'], ['People', x => x.people, 'num'],
      ['Last user', x => x.last_user], ['Screen', x => x.screen], ['App', x => (x.versions || []).join(', ')], ['Message', x => String(x.message || '').slice(0, 160)]],
      { onRow: x => openDrawer('Error details', h('pre', { class: 'addr small' }, `${x.message || ''}\n\n${x.stack || ''}`)), empty: 'No errors reported' })));
}

// ===================== boot =====================
function signOut(expired) {
  S.token = ''; S.me = null; sessionStorage.removeItem('bbtAdminToken');
  for (const k of Object.keys(cache)) delete cache[k];
  $('app').hidden = true; $('login').hidden = false;
  $('loginErr').textContent = expired ? 'Your session ended. Please sign in again.' : '';
}
async function start() {
  try { S.me = await api('me'); } catch { signOut(); return; }
  if (!['super_admin', 'auditor', 'godown_manager', 'bbt_admin', 'allocation_manager'].includes(S.me.role)) { signOut(); $('loginErr').textContent = 'This console is for the admin, the BBT admin, auditors, the stall manager and godown managers. Sellers use the phone app.'; return; }
  $('login').hidden = true; $('app').hidden = false;
  $('meName').textContent = S.me.displayName; $('meRole').textContent = (ROLES[S.me.realRole || S.me.role] || S.me.role) + (S.me.realRole && S.me.realRole !== S.me.role ? ' · full access' : '');
  buildNav();
  render();
  watchNotifications();
  
  if (canSee('purchases')) api('purchasing/summary').then(p => badge('purchases', p.pending_approval)).catch(() => {});
  if (canSee('orders')) api('shop/admin/summary').then(s => badge('orders', s.to_pack + s.needs_review)).catch(() => {});
  // New registrations show in the menu within two minutes, on any page.
  const joining = () => { if (S.token && isAdmin()) api('registrations').then(r => badge('staff', r.length)).catch(() => {}); };
  joining(); clearInterval(joiningTimer); joiningTimer = setInterval(joining, 120000);
}
let joiningTimer;
$('loginForm').addEventListener('submit', async e => {
  e.preventDefault();
  const f = new FormData(e.target), b = e.target.querySelector('.loginGo');
  b.disabled = true; $('loginErr').textContent = '';
  try {
    const r = await api('auth/login', { username: String(f.get('username')).trim(), password: String(f.get('password')).trim() });
    S.token = r.token; sessionStorage.setItem('bbtAdminToken', r.token); e.target.reset();
    await start();
  } catch (err) { $('loginErr').textContent = err.message; }
  finally { b.disabled = false; }
});
$('logout').onclick = async () => { await api('auth/logout', {}).catch(() => {}); signOut(); };
$('menuBtn').onclick = () => $('side').classList.toggle('open');
$('drawerClose').onclick = () => closeDrawer();
$('drawer').addEventListener('click', e => { if (e.target === $('drawer')) closeDrawer(); });
document.addEventListener('keydown', e => { if (e.key === 'Escape') closeDrawer(); });
// Mobile + WhatsApp code in two steps, as in the app: the number, then six boxes over one hidden field,
// so typing, deleting and pasting work as usual.
const otp = { mobile: '', sentAt: 0, resend: 30, valid: 300, busy: '', done: false, timer: 0 };
const otpWait = () => Math.max(0, otp.resend - Math.floor((Date.now() - otp.sentAt) / 1000));
const otpLeft = () => Math.max(0, otp.valid - Math.floor((Date.now() - otp.sentAt) / 1000));
function otpDraw() {
  const code = $('otpCode').value, wait = otpWait(), left = otpLeft();
  $('otpBoxes').classList.toggle('done', otp.done);
  $('otpBoxes').querySelectorAll('i').forEach((box, i) => {
    box.textContent = code[i] || '';
    box.classList.toggle('on', !!code[i]); box.classList.toggle('now', i === code.length && !otp.done);
  });
  const [text, spin] = otp.done ? ['Code is right'] : otp.busy ? [otp.busy, true] : !left ? ['This code has expired. Send a new one']
    : code ? [''] : wait ? ['Waiting for the WhatsApp code…', true] : ['No message yet? Type the code or send again'];
  // Only a changed text is written, so screen readers do not repeat it every second.
  if ($('otpState').textContent !== text) $('otpState').textContent = text;
  $('otpState').classList.toggle('waiting', !!spin);
  $('otpGo').disabled = !!otp.busy || otp.done || code.length < 6 || !left;
  $('otpCode').readOnly = !!otp.busy || otp.done; $('otpChange').disabled = !!otp.busy || otp.done;
  $('otpAgain').disabled = !!otp.busy || otp.done || wait > 0;
  $('otpAgain').textContent = wait ? `Send again in ${wait} s` : 'Send again';
  $('otpLeft').textContent = left ? ` · Valid for ${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}` : '';
  if (!left) clearInterval(otp.timer);
}
function otpStep(enter) {
  $('otpAsk').hidden = enter; $('otpEnter').hidden = !enter; $('loginErr').textContent = '';
  $('otpCode').value = ''; otp.busy = ''; otp.done = false; clearInterval(otp.timer);
  if (enter) { otp.timer = setInterval(otpDraw, 1000); otpDraw(); $('otpCode').focus(); }
}
async function otpSend() {
  if (otp.busy) return;
  const mobile = $('otpMobile').value.replace(/\D/g, '').replace(/^(0091|91|0)(?=\d{10}$)/, '');
  if (!/^[6-9]\d{9}$/.test(mobile)) { $('loginErr').textContent = 'Enter a 10-digit mobile number'; $('otpMobile').focus(); return; }
  otp.busy = 'Sending a new code…'; $('otpSend').disabled = true; $('loginErr').textContent = '';
  if (!$('otpEnter').hidden) otpDraw();
  try {
    const asked = Date.now(), r = await api('auth/otp/send', { mobile });
    Object.assign(otp, { mobile, sentAt: asked, resend: r.resendAfterS || 30, valid: (r.expiresInMin || 5) * 60 });
    $('otpTo').textContent = `+91 ${mobile.slice(0, 5)} ${mobile.slice(5)}`;
    otpStep(true);
  } catch (err) { $('loginErr').textContent = err.message; }
  finally { otp.busy = ''; $('otpSend').disabled = false; if (!$('otpEnter').hidden) otpDraw(); }
}
async function otpVerify() {
  if (otp.busy || otp.done || $('otpCode').value.length < 6 || !otpLeft()) return;
  otp.busy = 'Checking the code…'; $('loginErr').textContent = ''; otpDraw();
  try {
    const r = await api('auth/otp/verify', { mobile: otp.mobile, code: $('otpCode').value });
    otp.busy = ''; otp.done = true; otpDraw();
    await new Promise(ok => setTimeout(ok, 700)); // the boxes turn green
    S.token = r.token; sessionStorage.setItem('bbtAdminToken', r.token);
    await start();
    const problem = $('loginErr').textContent; // a seller, for example, may not use this page
    $('otpMobile').value = ''; otpStep(false); $('loginErr').textContent = problem;
  } catch (err) {
    $('loginErr').textContent = err.message; otp.busy = '';
    if (/code/i.test(err.message)) $('otpCode').value = ''; // wrong code: empty boxes for the next try
    otpDraw(); $('otpCode').focus();
  }
}
$('otpSend').onclick = $('otpAgain').onclick = otpSend;
$('otpChange').onclick = () => { otpStep(false); $('otpMobile').focus(); };
$('otpCode').addEventListener('input', e => {
  e.target.value = e.target.value.replace(/\D/g, '').slice(0, 6);
  otpDraw(); if (e.target.value.length === 6) otpVerify();
});
$('otpCode').addEventListener('paste', e => { // "123 456" pasted from a message
  e.preventDefault(); if (e.target.readOnly) return;
  e.target.value = e.clipboardData.getData('text').replace(/\D/g, '').slice(0, 6); e.target.dispatchEvent(new Event('input'));
});
$('otpForm').addEventListener('submit', e => { e.preventDefault(); if ($('otpEnter').hidden) otpSend(); else otpVerify(); });
// Mobile number first, as in the app. Only username and password when the server cannot send codes.
function loginWay(mobile) {
  $('loginWays').classList.toggle('user', !mobile);
  $('wayUser').setAttribute('aria-selected', String(!mobile)); $('wayMobile').setAttribute('aria-selected', String(mobile));
  $('loginForm').hidden = mobile; $('otpForm').hidden = !mobile; $('loginErr').textContent = '';
}
$('wayUser').onclick = () => loginWay(false);
$('wayMobile').onclick = () => loginWay(true);
$('pwShow').onclick = e => {
  const show = $('loginPw').type === 'password';
  $('loginPw').type = show ? 'text' : 'password'; e.target.textContent = show ? 'Hide' : 'Show'; e.target.setAttribute('aria-pressed', String(show));
};
api('auth/options').then(o => { $('loginWays').hidden = !o.otp; if (!o.otp) loginWay(false); }).catch(() => {});
window.addEventListener('hashchange', () => { closeDrawer(true); render(); });
// The other script files add their pages first.
addEventListener('DOMContentLoaded', () => { if (S.token) start(); else signOut(); });
