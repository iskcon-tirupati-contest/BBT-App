'use strict';
// Stock changes by hand, more-time requests, the stall / staff / book reports, passwords and installing the admin on a computer.
// Same rules as the Android admin (StockEdit.kt, Extensions.kt, TeamReports.kt, MyProfile.kt). Helpers are in admin.js.

const minutesText = m => [m >= 60 ? `${Math.floor(m / 60)} h` : '', m % 60 || !m ? `${m % 60} min` : ''].filter(Boolean).join(' ');
const canAllocate = () => ['super_admin', 'allocation_manager'].includes(S.me.role);

// ===================== Filters for a list of books =====================
const noBarcode = b => !(b.barcodes || []).length && !b.isbn, noMinimum = b => !(b.effective_price_paise > 0), noMaximum = b => !(b.max_price_paise > Math.max(0, b.effective_price_paise || 0));
const PRICE_FLAGS = [{ key: 'nomin', label: 'No minimum price', group: 'Price', test: noMinimum }, { key: 'nomax', label: 'No maximum price', group: 'Price', test: noMaximum }, { key: 'nobarcode', label: 'No barcode', group: 'Barcode', test: noBarcode }];
/**
 * Shop-style filters: a list with counts on the left, and what is chosen as pills with an x above the results.
 * Ticks narrow the list together. The language is apart: langBox(search box) puts its button inside the box, as in the app. flags: {key, label, group, test, off?}; off(row) must hold while the flag is not ticked.
 */
function facets(flags, params, onChange) {
  const on = new Set((params.get('only') || '').split(',').filter(k => flags.some(f => f.key === k))), langs = new Set((params.get('lang') || '').split(',').filter(Boolean).slice(0, 1));
  const side = h('aside', { class: 'facets' }), pills = h('div', { class: 'picked' }), list = h('div', { class: 'facetList' });
  const more = btn('Filters', () => side.classList.toggle('open'), 'ghost facetToggle');
  side.append(more, list);
  const langBtn = h('button', { type: 'button', class: 'langBtn', 'aria-haspopup': 'true', 'aria-expanded': 'false', onclick: () => openLangs(grid.hidden) }), grid = h('div', { class: 'langGrid', hidden: true });
  const openLangs = yes => { grid.hidden = !yes; langBtn.setAttribute('aria-expanded', yes); };
  const pickLang = l => { openLangs(false); langBtn.focus(); change(() => { langs.clear(); if (l) langs.add(l); }); };
  const flagsOk = (r, chosen) => flags.every(f => (chosen.has(f.key) ? f.test(r) : !f.off || f.off(r)));
  const change = fn => { fn(); onChange(); };
  const flip = (set, k) => change(() => (set.has(k) ? set.delete(k) : set.add(k)));
  const tick = (label, n, set, k) => h('label', { class: 'facet' + (!n && !set.has(k) ? ' none' : '') }, h('input', { type: 'checkbox', checked: set.has(k), 'data-k': k, onchange: () => flip(set, k) }), h('span', null, label), h('i', null, n0(n)));
  const one = (label, set, k) => h('button', { type: 'button', class: 'pickedOne', 'aria-label': `Remove filter ${label}`, onclick: () => flip(set, k) }, label, h('span', { 'aria-hidden': 'true' }, '\u00d7'));
  return {
    side, pills,
    langBox(input) {
      const box = h('div', { class: 'langFind' }, input, langBtn, grid);
      box.addEventListener('focusout', e => { if (!box.contains(e.relatedTarget)) openLangs(false); });
      box.addEventListener('keydown', e => { if (e.key === 'Escape' && !grid.hidden) { openLangs(false); langBtn.focus(); } });
      return box;
    },
    query: () => [langs.size ? 'lang=' + [...langs].map(encodeURIComponent).join(',') : '', on.size ? 'only=' + [...on].join(',') : ''].filter(Boolean).join('&'),
    /** Gives the rows that match, and draws the counts for what each tick would show. */
    apply(rows) {
      const inLang = r => !langs.size || langs.has(r.language), byFlags = rows.filter(r => flagsOk(r, on));
      const names = [...new Set([...rows.map(r => r.language), ...langs])].filter(Boolean).sort();
      const groups = [...new Set(flags.map(f => f.group))].map(g => [g, flags.filter(f => f.group === g).map(f => tick(f.label, rows.filter(r => inLang(r) && flagsOk(r, new Set([...on, f.key]))).length, on, f.key))]);
      const tile = (l, label, n) => h('button', { type: 'button', class: (l ? langs.has(l) : !langs.size) ? 'on' : '', onclick: () => pickLang(l) }, label, h('i', null, n0(n)));
      langBtn.textContent = ([...langs][0] || 'All languages') + ' \u25be';
      langBtn.classList.toggle('on', langs.size > 0);
      grid.replaceChildren(tile('', 'All', byFlags.length), ...names.map(l => tile(l, l, byFlags.filter(r => r.language === l).length)));
      const focus = list.contains(document.activeElement) ? document.activeElement.dataset.k : null;
      list.replaceChildren(...groups.map(([g, items]) => h('fieldset', null, h('legend', null, g), items)));
      if (focus) [...list.querySelectorAll('input')].find(i => i.dataset.k === focus)?.focus();
      const n = on.size + langs.size;
      more.textContent = on.size ? `Filters (${on.size})` : 'Filters';
      pills.replaceChildren(...flags.filter(f => on.has(f.key)).map(f => one(f.label, on, f.key)), ...[...langs].map(l => one(l, langs, l)), ...(n ? [h('button', { type: 'button', class: 'clearAll', onclick: () => change(() => { on.clear(); langs.clear(); }) }, 'Clear filters')] : []));
      pills.hidden = !n;
      return byFlags.filter(inLang);
    },
  };
}

// ===================== Stock by hand =====================
const REASONS = [['correction', 'Correction'], ['damaged', 'Damaged'], ['lost', 'Lost'], ['found', 'Found'], ['other', 'Other']];
const stockChanged = bookId => { forget('books'); closeDrawer(true); Promise.resolve(refreshStock(bookId)).catch(e => toast(e.message, true)); };

/** Buttons above one place's stock: add, clear, and the restock list of the last close. */
function placeTools(place, locs, rows, pending) {
  const pack = pending.filter(r => r.locationId === place.id), sold = pack.reduce((n, r) => n + r.lines.reduce((s, l) => s + l.sold, 0), 0);
  return h('div', null,
    h('div', { class: 'actions', style: 'margin:0 0 12px' }, btn('+ Add stock', () => addStockDrawer(place, locs, rows), 'primary'), btn('Scan round', () => (location.hash = `#/inventory?tab=codes&location=${place.id}`), 'ghost'), btn('Clear all stock', () => clearDrawer(place, locs, rows), 'danger'),
      btn('History of changes', () => (location.hash = `#/inventory?tab=adjust&location=${place.id}`), 'ghost')),
    pack.length ? h('a', { class: 'alertCard', href: '#/allocate?tab=restock', style: 'display:block;margin-bottom:14px' }, h('b', null, 'Restock for the next day'), h('small', null, `${plural(sold, 'book was', 'books were')} sold here. Check and send the same books`)) : null,
    h('p', { class: 'muted small' }, 'Click a book to change its quantity or price, or to see its history.'));
}
function addStockDrawer(place, locs, rows) {
  const godowns = locs.filter(l => l.kind === 'godown' && l.id !== place.id);
  const from = sel([...godowns.map(g => [g.id, 'From ' + g.name]), ['', 'Not from a godown (only this place gets more)']], place.kind === 'stall' ? godowns[0]?.id : '');
  const have = b => (from.value ? n0(rows.find(r => r.location_id === from.value && r.book_id === b.id)?.quantity) : '');
  const lines = lineEditor({ qtyLabel: 'Add', hint: have });
  openDrawer('Add stock · ' + place.name, guarded(panel(null, h('div', { class: 'row', style: 'margin-bottom:12px' }, field('Where do the books come from?', from, 'grow')), lines.el, h('div', { class: 'actions' }, btn('Add to ' + place.name, async e => {
    const src = from.value;
    if (await run(e.target, async () => mutate('adjustments', { locationId: place.id, counterpartId: src || undefined, reason: src ? 'correction' : 'found', notes: src ? 'Stock added from ' + locName(locs, src) : 'Stock added', lines: lines.lines().map(l => ({ bookId: l.book.id, delta: l.qty })) }), 'Stock added')) stockChanged();
  }, 'primary')))));
}
function clearDrawer(place, locs, rows) {
  const here = rows.filter(r => r.location_id === place.id && r.quantity > 0), units = here.reduce((n, r) => n + r.quantity, 0);
  if (!here.length) return toast('There is no stock here');
  const godowns = locs.filter(l => l.kind === 'godown' && l.id !== place.id);
  const to = sel([...godowns.map(g => [g.id, 'Put them back in ' + g.name]), ['', 'Only make it 0 (the books are not here)']], godowns[0]?.id ?? '');
  openDrawer('Clear all stock · ' + place.name, panel(null, h('p', null, h('b', null, `${plural(units, 'book')} of ${plural(here.length, 'title')} become 0 here.`), ' The history keeps what was here.'), field('What happens to the books?', to), h('div', { class: 'actions' }, btn('Clear all', async e => {
    if (!confirm(`Clear all ${n0(units)} books at ${place.name}?`)) return;
    if (await run(e.target, () => mutate('adjustments', { locationId: place.id, clear: true, counterpartId: to.value || undefined, reason: 'correction', notes: to.value ? 'All stock sent back to ' + locName(locs, to.value) : 'All stock cleared' }), `${place.name} is empty now`)) stockChanged();
  }, 'danger'))));
}
/** One book at one place: its quantity here, and its price (one price for the book, the same everywhere). */
function quantityDrawer(r, locs) {
  const place = locName(locs, r.location_id), rupees = p => (p > 0 ? String(p / 100) : ''), oldMax = r.max_price_paise > r.effective_price_paise ? r.max_price_paise : 0;
  const qty = inp({ type: 'number', min: 0, step: 1, value: r.quantity }), why = sel(REASONS), note = inp({ placeholder: 'Optional' });
  const min = inp({ inputmode: 'decimal', value: rupees(r.effective_price_paise), placeholder: '₹' }), max = inp({ inputmode: 'decimal', value: rupees(oldMax), placeholder: 'Empty = one price only' });
  const save = async e => {
    const to = Number(qty.value);
    if (qty.value === '' || !Number.isInteger(to) || to < 0) return toast('Type the new quantity', true);
    const done = await run(e.target, async () => {
      const lo = min.value.trim() ? toPaise(min.value) : 0, hi = max.value.trim() ? toPaise(max.value) : 0;
      const loChanged = lo !== Math.max(0, r.effective_price_paise || 0), hiChanged = hi !== oldMax;
      if (loChanged && !lo) throw new Error('Type the minimum price');
      if (hi && hi <= lo) throw new Error('The maximum price must be more than the minimum price');
      const said = [];
      if (to !== r.quantity) { await mutate('adjustments', { locationId: r.location_id, reason: why.value, notes: note.value.trim() || 'Quantity changed', lines: [{ bookId: r.book_id, to, seen: r.quantity }] }); said.push(`${r.quantity} → ${to}`); r.quantity = to; }
      if (loChanged) { await mutate('books/price', { bookId: r.book_id, pricePaise: lo }); r.effective_price_paise = lo; }
      if (hiChanged) await mutate('books/offer-setup', { bookId: r.book_id, maxPricePaise: hi || null });
      if (loChanged || hiChanged) said.push(`price ${lo ? rs(lo) : 'no minimum'}${hi ? ' to ' + rs(hi) : ''} at every stall`);
      return said.length ? `${r.title}: ${said.join(', ')}` : 'Nothing was changed';
    }, m => m);
    if (done) stockChanged(r.book_id);
  };
  // How sellers see it: kept on top at this stall or in the order of sales, and the cover photo. Saved at once.
  const isStall = locs.find(l => l.id === r.location_id)?.kind === 'stall';
  const pin = h('input', { type: 'checkbox', checked: !!r.pinned }), file = h('input', { type: 'file', accept: 'image/*', hidden: true });
  // Both save themselves, so closing the panel must not warn about them.
  for (const x of [pin, file]) x.addEventListener('input', e => e.stopPropagation());
  pin.addEventListener('change', async e => {
    e.stopPropagation();
    const on = pin.checked;
    if (await run(pin, () => mutate('stalls/pin', { locationId: r.location_id, bookId: r.book_id, pinned: on }), on ? `${r.title} is kept on top at ${place}` : `${r.title} is back in the order of sales`)) { r.pinned = on; refreshStock(r.book_id); } else pin.checked = !on;
  });
  const setCover = async photo => {
    const c = await run(null, () => mutate('books/cover', { bookId: r.book_id, photo }), photo ? 'Cover saved' : 'Cover removed');
    if (c) { r.cover_id = c.coverId || null; forget('books'); refreshStock(r.book_id); pic.replaceChildren(...coverPart()); }
  };
  file.addEventListener('change', async e => { e.stopPropagation(); if (file.files[0]) await setCover(await fileToJpeg(file.files[0])); file.value = ''; });
  const coverPart = () => [cover(r), h('div', { class: 'actions' }, btn(r.cover_id ? 'Change cover' : 'Add cover', () => file.click(), 'ghost sm'), r.cover_id ? btn('Remove', () => setCover(null), 'danger sm') : null)];
  const pic = h('div', { style: 'width:120px' }, coverPart());
  openDrawer(r.title, guarded(h('div', null,
    panel(`Quantity at ${place}`, h('p', null, 'Now ', h('b', null, n0(r.quantity)), ' books'), h('div', { class: 'row' }, field('New quantity', qty), field('Reason', why), field('Note', note, 'grow'))),
    isStall ? panel(`On the Sell screen of ${place}`, h('div', { style: 'display:flex;gap:18px;align-items:flex-start;flex-wrap:wrap' }, pic, file,
      h('div', { style: 'flex:1;min-width:200px' }, h('label', { style: 'display:flex;gap:10px;align-items:center;font-weight:600' }, pin, 'Keep on top'),
        h('p', { class: 'muted small' }, 'Sellers see it first, before the best sellers. Without it, its place comes from this stall\'s sales, worked out every night.')))) : null,
    panel('Price at every stall', h('p', { class: 'muted small' }, 'A book has one price. Changing it here changes it at all stalls from today. The online store sells at the maximum.'), h('div', { class: 'row' }, field('Minimum price (₹)', min, 'grow'), field('Maximum price (₹)', max, 'grow'))),
    h('div', { class: 'actions' }, btn('Save', save, 'primary'), btn('History of this book', () => ledgerDrawer(r.location_id, r.book_id, `${r.title} · ${place}`), 'ghost')))));
}
const changeText = l => `${l.title} (${l.language}): ` + (l.from == null ? (l.delta > 0 ? '+' : '') + l.delta : `${n0(l.from)} → ${n0(l.to)}`);
function changesTable(rows) {
  return table(rows, [['When', r => fmt(r.created_at)], ['Who', r => h('b', null, r.created_by_name || r.created_by_username)], ['Place', r => r.location_name + (r.counterpart_name ? ' ⇄ ' + r.counterpart_name : '')],
    ['What changed', r => h('span', null, r.lines.slice(0, 3).map(l => h('div', null, changeText(l))), r.lines.length > 3 ? h('span', { class: 'muted small' }, `and ${r.lines.length - 3} more titles`) : null)],
    ['Books', r => { const n = r.lines.reduce((s, l) => s + l.delta, 0); return h('b', { style: n < 0 ? 'color:var(--bad)' : 'color:var(--ok)' }, (n > 0 ? '+' : '') + n0(n)); }, 'num'], ['Why', r => [REASONS.find(x => x[0] === r.reason)?.[1], r.notes].filter(Boolean).join(': ')]],
  { empty: 'No quantity was changed by hand yet', onRow: r => openDrawer(`${r.location_name} · ${fmt(r.created_at)}`, panel(`By ${r.created_by_name || r.created_by_username}`, h('p', null, r.notes), table(r.lines, [['Title', l => l.title], ['Language', l => l.language], ['From', l => (l.from == null ? '' : n0(l.from)), 'num'], ['To', l => (l.to == null ? '' : n0(l.to)), 'num'], ['Change', l => (l.delta > 0 ? '+' : '') + l.delta, 'num']]))) });
}

/** Supplier field that suggests the names we know. */
function supplierInput(attrs = {}) {
  const list = h('datalist', { id: 'dl' + uuid() });
  api('suppliers/names').then(a => list.append(...a.map(n => h('option', { value: n })))).catch(() => {});
  const input = inp({ placeholder: 'Type or pick a supplier', autocomplete: 'off', ...attrs });
  input.setAttribute('list', list.id);
  return { input, list };
}
/** Adds a title that is not in the catalogue yet, right where books are picked. */
function newBookInline(onAdd) {
  const f = { title: inp({ placeholder: 'Book name' }), language: inp({ value: 'English' }), price: inp({ inputmode: 'decimal', placeholder: '₹ (can be set later)' }), barcode: inp({ placeholder: 'Optional' }) };
  const box = h('details', { class: 'more' }, h('summary', null, '+ New book (not in the list)'), h('div', { class: 'row', style: 'margin-top:8px' }, field('Book name', f.title, 'grow'), field('Language', f.language), isAdmin() ? field('Price', f.price) : null, field('Barcode', f.barcode), btn('Add book', async e => {
    if (!f.title.value.trim()) return toast('Type the book name', true);
    const r = await run(e.target, async () => mutate('books/create', { title: f.title.value.trim(), language: f.language.value.trim(), sku: 'BBT-' + uuid().replace(/-/g, '').slice(0, 20), pricePaise: isAdmin() && f.price.value.trim() ? toPaise(f.price.value) : undefined, barcode: f.barcode.value.trim() || undefined }), 'Book added');
    if (!r) return;
    forget('books'); f.title.value = f.price.value = f.barcode.value = ''; box.open = false;
    onAdd({ effective_price_paise: 0, ...r.book });
  }, 'ghost')));
  return box;
}

// ===================== More time on a shift =====================
async function extensionInbox() {
  const rows = isAdmin() ? await api('extensions?status=pending').catch(() => []) : [];
  if (!rows.length) return null;
  const decide = (x, approve, minutes) => async e => { if (await run(e.target, () => mutate('extensions/decide', { extensionId: x.id, approve, minutes: approve ? minutes() : undefined }), approve ? 'Approved' : 'Declined')) reload(); };
  return panel('Asking for more time', h('div', { class: 'cardGrid' }, rows.map(x => {
    const m = sel([...new Set([30, 60, 90, 120, 180, x.minutes])].filter(n => n <= x.minutes).sort((a, b) => a - b).map(n => [n, minutesText(n)]), x.minutes);
    return h('div', { class: 'miniCard' }, h('b', null, `${x.staffName} · ${x.locationName}`), h('small', null, `Asks for ${minutesText(x.minutes)} after ${time(x.endsAt)}, ${fmtDay(x.businessDate)}`), x.reason ? h('p', null, `“${x.reason}”`) : null,
      h('div', { class: 'actions' }, m, btn('Approve', decide(x, true, () => Number(m.value)), 'primary'), btn('Decline', decide(x, false), 'danger')));
  })));
}

// ===================== The stall manager's staff list =====================
async function allocatorStaff() {
  const rows = await staffList(), q = inp({ placeholder: 'Search name, code or mobile' }), out = h('div');
  const draw = () => { const s = q.value.trim().toLowerCase(); out.replaceChildren(table(rows.filter(w => !s || [nameOf(w), w.username, w.mobile, w.employee_code].some(v => String(v || '').toLowerCase().includes(s))), [['Name', w => h('b', null, nameOf(w))], ['Role', w => ROLES[w.role]], ['Mobile', w => (w.mobile ? h('a', { href: 'tel:' + w.mobile }, w.mobile) : '')], ['Stalls they know', w => w.location_names.join(', ')]], { empty: 'Nobody found' })); };
  q.addEventListener('input', draw); draw();
  return h('div', null, panel(null, q), out);
}

// ===================== Reports =====================
const PRESENCE = { present: 'Present', on_duty: 'On duty', absent: 'Absent', absent_not_closed: 'Absent, not closed', not_yet: 'Not yet' };
const period = r => (r.from === r.to ? fmtDay(r.from) : `${fmtDay(r.from)} to ${fmtDay(r.to)}`);
const paper = (title, r, ...kids) => h('section', null, h('div', { class: 'top' }, h('div', null, h('h1', null, 'BBT Tirupati'), h('b', null, title)), h('div', null, h('p', null, h('b', null, period(r))))), ...kids);
const paperTable = (heads, rows) => h('table', null, cells('th', heads), rows.map(r => cells('td', r)));
const paperKv = list => h('table', null, h('tr', null, list.map(([k]) => h('th', null, k))), h('tr', null, list.map(([, v]) => h('td', null, h('b', null, v)))));

/** From / To with quick choices; load(from, to) draws below. */
function periodPage(p, load, { start = istDay(), extra } = {}) {
  const from = inp({ type: 'date', value: p.get('from') || start, max: istDay() }), to = inp({ type: 'date', value: p.get('to') || istDay(), max: istDay() }), out = h('div', null, spinner());
  let turn = 0;
  const show = async () => {
    const me = ++turn;
    out.replaceChildren(spinner());
    try { if (from.value > to.value) throw new Error('"From" is after "To"'); const n = await load(from.value, to.value); if (me === turn) out.replaceChildren(n); } catch (e) { if (me === turn) out.replaceChildren(h('div', { class: 'empty' }, e.message)); }
  };
  const quick = (l, f, t) => btn(l, () => { from.value = f; to.value = t; show(); }, 'ghost sm');
  extra?.addEventListener('change', show); show();
  return h('div', null, panel(null, h('div', { class: 'row' }, field('From', from), field('To', to), extra ? field('Stall', extra) : null, btn('Show', show)), h('div', { class: 'actions' }, quick('Today', istDay(), istDay()), quick('Yesterday', istDay(-1), istDay(-1)), quick('7 days', istDay(-6), istDay()), quick('This month', istMonth() + '-01', istDay()))), out);
}
const stallChoice = async p => sel([['', 'All stalls'], ...(await locations()).filter(l => l.kind === 'stall').map(l => [l.id, l.name])], p.get('location') || '');

async function stallReport(p) {
  const loc = await stallChoice(p);
  return periodPage(p, async (from, to) => {
    const r = await api(`reports/stall-days?from=${from}&to=${to}${loc.value ? '&locationId=' + loc.value : ''}`), t = r.totals;
    const photo = (id, label) => (id ? h('div', { class: 'shot', onclick: () => openDrawer(label, h('div', { class: 'photos' }, authImg('attendance/photo/' + id, label))) }, authImg('attendance/photo/' + id, label), h('small', null, label)) : null);
    const counted = d => d.closings.filter(c => c.countedCashPaise != null).map(c => { const diff = c.countedCashPaise - c.expectedCashPaise; return h('p', { class: 'small', style: diff ? 'color:var(--bad)' : 'color:var(--ok)' }, `Cash counted by ${c.closedBy || 'the system'}: ${rs(c.countedCashPaise)}${diff ? ` (${diff > 0 ? '+' : '−'}${rs(Math.abs(diff))})` : ', matches'}`); });
    return h('div', null, h('div', { class: 'kpis' }, kpi('Sales', rs(t.netPaise), plural(t.sales, 'bill'), 'good'), kpi('Cash', rs(t.cashPaise)), kpi('UPI', rs(t.upiPaise), upiSplit(t.upiPaise, t.offlinePaise)), kpi('Books sold', n0(t.booksSold), t.freeBooks ? `+ ${t.freeBooks} free` : null), kpi('Books given to stalls', n0(t.booksGiven)), kpi('Returns', rs(t.refundPaise))),
      r.days.length ? h('div', { class: 'actions', style: 'margin:0 0 14px' }, btn('Print or save as PDF', () => printStalls(r), 'primary')) : h('div', { class: 'empty' }, 'Nothing happened at the stalls in this period'),
      r.days.map(d => panel(`${d.locationName} · ${fmtDay(d.day)}`, h('div', { class: 'kpis' }, kpi('Sales', rs(d.netPaise), `cash ${rs(d.cashPaise)} · UPI ${rs(d.upiPaise)}${d.offlinePaise ? ` (Offline QR ${rs(d.offlinePaise)})` : ''}`), kpi('Books sold', n0(d.booksSold), plural(d.sales, 'bill')), kpi('Books given', n0(d.booksGiven), d.booksTakenBack ? `${d.booksTakenBack} taken back` : null), kpi('Books left', n0(d.stockEnd))),
        table(d.people, [['In charge', w => h('b', null, w.name)], ['Attendance', w => statusPill(w.status)], ['In', w => time(w.checkinAt)], ['Out', w => time(w.checkoutAt)], ['Worked', w => (w.workedMinutes ? minutesText(w.workedMinutes) + (w.extraMinutes ? ` (${minutesText(w.extraMinutes)} extra)` : '') : '')], ['Books', w => n0(w.books), 'num'], ['Sales', w => rs(w.salesPaise), 'num'], ['Photos', w => h('div', { class: 'shots' }, photo(w.checkinPhotoId, 'Opening'), photo(w.checkoutPhotoId, 'Closing'))]], { empty: 'Nobody was allocated' }), counted(d))),
      r.books ? panel('Books at this stall', table(r.books, [['Book', b => b.title], ['Language', b => b.language], ['Given', b => n0(b.given), 'num'], ['Sold', b => n0(b.sold), 'num'], ['Left', b => n0(b.left), 'num']])) : r.days.length ? h('p', { class: 'muted' }, 'Choose one stall and one day to see each book: given, sold and left.') : null);
  }, { extra: loc });
}
function printStalls(r) {
  const make = async () => {
    const ids = [...new Set(r.days.flatMap(d => d.people.flatMap(w => [w.checkinPhotoId, w.checkoutPhotoId])).filter(Boolean))].slice(0, 80), pics = {};
    for (let i = 0; i < ids.length; i += 6) await Promise.all(ids.slice(i, i + 6).map(async id => { try { pics[id] = URL.createObjectURL(await api('attendance/photo/' + id, undefined, { blob: true })); } catch { /* the report goes on without this photo */ } }));
    const shot = (id, label) => (pics[id] ? h('div', { class: 'shot' }, h('img', { src: pics[id] }), h('small', null, label)) : null), t = r.totals;
    return [paper('Stall report', r, paperKv([['Sales', rs(t.netPaise)], ['Cash', rs(t.cashPaise)], ['UPI', rs(t.upiPaise)], ['Books sold', n0(t.booksSold)], ['Books given', n0(t.booksGiven)]]),
      r.days.map(d => h('div', { class: 'keep' }, h('h2', null, `${d.locationName} · ${fmtDay(d.day)}`), h('p', null, `Sales ${rs(d.netPaise)} (cash ${rs(d.cashPaise)}, UPI ${rs(d.upiPaise)}) · ${plural(d.booksSold, 'book')} sold in ${plural(d.sales, 'bill')} · ${n0(d.booksGiven)} given · ${n0(d.stockEnd)} left`),
        d.people.length ? paperTable([['In charge'], ['Attendance'], ['In'], ['Out'], ['Worked'], ['Books', 1], ['Sales', 1]], d.people.map(w => [[w.name], [PRESENCE[w.status]], [time(w.checkinAt)], [time(w.checkoutAt)], [w.workedMinutes ? minutesText(w.workedMinutes) + (w.extraMinutes ? ` (${minutesText(w.extraMinutes)} extra)` : '') : '—'], [n0(w.books), 1], [rs(w.salesPaise), 1]])) : h('p', null, 'Nobody was allocated'),
        h('div', { class: 'shots' }, d.people.flatMap(w => [shot(w.checkinPhotoId, 'Open: ' + w.name), shot(w.checkoutPhotoId, 'Close: ' + w.name)])),
        d.closings.filter(c => c.countedCashPaise != null).map(c => h('p', null, `Cash counted by ${c.closedBy || 'the system'}: ${rs(c.countedCashPaise)}, expected ${rs(c.expectedCashPaise)}`)))),
      r.books ? [h('h2', null, 'Books at the stall'), paperTable([['Book'], ['Given', 1], ['Sold', 1], ['Left', 1]], r.books.map(b => [[`${b.title} (${b.language})`], [n0(b.given), 1], [n0(b.sold), 1], [n0(b.left), 1]]))] : null)];
  };
  printPages('Stall report ' + period(r), make());
}

async function staffReport(p) {
  return periodPage(p, async (from, to) => {
    const r = await api(`reports/staff?from=${from}&to=${to}`), rows = [...r.rows].sort((a, b) => b.salesPaise - a.salesPaise);
    return table(rows, [['Name', w => h('b', null, w.name)], ['Role', w => ROLES[w.role] || w.role], ['Present', w => w.daysPresent, 'num'], ['Absent', w => w.daysAbsent, 'num'], ['Worked', w => minutesText(w.workedMinutes)], ['Extra', w => (w.extraMinutes ? minutesText(w.extraMinutes) : '')], ['Books', w => n0(w.books), 'num'], ['Sales', w => rs(w.salesPaise), 'num'], ['Incentive', w => rs(w.incentivePaise), 'num'], ['Incentive till now', w => rs(w.incentiveTillNowPaise), 'num']],
      { onRow: w => staffReportDrawer(w.staffId, from, to), empty: 'No staff yet' });
  }, { start: istMonth() + '-01' });
}
function staffReportDrawer(id, from, to) {
  wideNext = true;
  drawerLoad('Staff report', async () => {
    const r = await api(`reports/staff/${id}?from=${from}&to=${to}`), t = r.totals, days = [...r.days].sort((a, b) => a.day.localeCompare(b.day)), busy = [...days].reverse().filter(d => d.shifts.length || d.books || d.salesPaise);
    $('drawerTitle').textContent = `${r.staff.name} · ${period(r)}`;
    return h('div', null, h('div', { class: 'actions', style: 'margin:0 0 14px' }, btn('Print or save as PDF', () => printStaff(r, days), 'primary'), isAdmin() ? btn('Open profile', () => staffDrawer(id), 'ghost') : null),
      h('div', { class: 'kpis' }, kpi('Present', plural(t.daysPresent, 'day'), null, 'good'), kpi('Absent', plural(t.daysAbsent, 'day'), null, t.daysAbsent ? 'alert' : ''), kpi('Time worked', minutesText(t.workedMinutes), t.extraMinutes ? `${minutesText(t.extraMinutes)} extra` : null), kpi('Sales', rs(t.salesPaise), plural(t.sales, 'bill')), kpi('Books sold', n0(t.books)), kpi('Incentive', rs(t.incentivePaise), 'in this period'), kpi('Incentive till now', rs(t.incentiveTillNowPaise))),
      days.length > 1 ? panel('Sales by day', dayBars(days)) : null,
      panel('Day by day', table(busy, [['Day', d => fmtDay(d.day)], ['Stall', d => d.shifts.map(s => s.locationName).join(', ')], ['Attendance', d => h('span', null, d.shifts.map(s => statusPill(s.status)))], ['In', d => d.shifts.map(s => time(s.checkinAt)).join(', ')], ['Out', d => d.shifts.map(s => time(s.checkoutAt)).join(', ')], ['Books', d => n0(d.books), 'num'], ['Sales', d => rs(d.salesPaise), 'num'], ['Stall sold', d => (d.teamPaise ? rs(d.teamPaise) : ''), 'num'], ['Share', d => (d.creditPaise ? rs(d.creditPaise) : ''), 'num'], ['Incentive', d => rs(d.incentivePaise), 'num']], { empty: 'No shifts or sales in this period' }),
        h('p', { class: 'muted small' }, `Share = what the stall sold in the shift ÷ ${r.creditDivisor}, the same for everyone present. When the shares of a month pass ${rs(r.thresholdPaise)}, the incentive is ${r.rateBps / 100}% of everything above it.`)),
      busy.some(d => d.titles.length) ? panel('Sales by date', busy.filter(d => d.titles.length).map(d => h('div', { class: 'dayTable' }, h('h4', null, fmtDay(d.day)), table(d.titles, [['Book', b => b.title], ['Language', b => b.language], ['Price', b => (b.free ? 'Free' : rs(b.pricePaise)), 'num'], ['Qty', b => n0(b.quantity), 'num'], ['Amount', b => (b.free ? '' : rs(b.paise)), 'num']]),
        h('p', { class: 'dayTotal' }, d.discountPaise ? `Discount −${rs(d.discountPaise)} · ` : '', `${plural(d.books, 'book')} · `, h('b', null, 'Total ' + rs(d.salesPaise))))), h('p', { class: 'dayTotal' }, h('b', null, 'Grand total ' + rs(t.salesPaise)))) : null,
      r.books.length ? panel('Books sold', table(r.books, [['Book', b => b.title], ['Language', b => b.language], ['Books', b => n0(b.quantity), 'num'], ['Amount', b => rs(b.paise), 'num']])) : null);
  });
}
function printStaff(r, days) {
  const t = r.totals, max = Math.max(1, ...days.map(d => d.salesPaise)), busy = days.filter(d => d.shifts.length || d.books || d.salesPaise);
  printPages(`${r.staff.name} ${period(r)}`, [paper(r.staff.name, r, h('p', null, [ROLES[r.staff.role], r.staff.employeeCode, r.staff.mobile].filter(Boolean).join(' · ')),
    paperKv([['Days present', t.daysPresent], ['Days absent', t.daysAbsent], ['Time worked', minutesText(t.workedMinutes)], ['Extra time', minutesText(t.extraMinutes)]]), paperKv([['Sales', rs(t.salesPaise)], ['Books sold', n0(t.books)], ['Incentive', rs(t.incentivePaise)], ['Incentive till now', rs(t.incentiveTillNowPaise)]]),
    days.length > 1 ? [h('h2', null, 'Sales by day'), h('div', { class: 'graph' }, days.map(d => h('i', { style: `height:${Math.max(1, (d.salesPaise / max) * 100)}%` })))] : null,
    busy.length ? [h('h2', null, 'Day by day'), paperTable([['Day'], ['Stall'], ['Attendance'], ['In'], ['Out'], ['Books', 1], ['Sales', 1], ['Incentive', 1]], busy.map(d => [[fmtDay(d.day)], [d.shifts.map(s => s.locationName).join(', ')], [d.shifts.map(s => PRESENCE[s.status]).join(', ')], [d.shifts.map(s => time(s.checkinAt)).join(', ')], [d.shifts.map(s => time(s.checkoutAt)).join(', ')], [n0(d.books), 1], [rs(d.salesPaise), 1], [rs(d.incentivePaise), 1]]))] : null,
    r.books.length ? [h('h2', null, 'Books sold'), paperTable([['Book'], ['Books', 1], ['Amount', 1]], r.books.map(b => [[`${b.title} (${b.language})`], [n0(b.quantity), 1], [rs(b.paise), 1]]))] : null)]);
}

const BOOK_ORDERS = { most: ['Most sold first', (a, b) => b.sold - a.sold || b.salesPaise - a.salesPaise], least: ['Least sold first', (a, b) => a.sold - b.sold || b.godownQty - a.godownQty], godown: ['Most in godown first', (a, b) => b.godownQty - a.godownQty], name: ['By name', (a, b) => a.title.localeCompare(b.title)] };
async function bookReport(p) {
  const loc = await stallChoice(p);
  return periodPage(p, async (from, to) => {
    const r = await api(`reports/books?from=${from}&to=${to}${loc.value ? '&locationId=' + loc.value : ''}`);
    const order = sel(Object.entries(BOOK_ORDERS).map(([k, v]) => [k, v[0]])), only = h('input', { type: 'checkbox' }), q = inp({ placeholder: 'Search title, SKU or language' }), out = h('div');
    let rows = [];
    const sum = k => rows.reduce((n, b) => n + b[k], 0);
    const draw = () => {
      const s = q.value.trim().toLowerCase();
      rows = r.rows.filter(b => (!only.checked || b.godownQty > 0) && (!s || [b.title, b.sku, b.language].some(v => String(v || '').toLowerCase().includes(s)))).sort(BOOK_ORDERS[order.value][1]);
      out.replaceChildren(h('div', { class: 'kpis' }, kpi('Books sold', n0(sum('sold')), null, 'good'), kpi('Sales', rs(sum('salesPaise'))), kpi('Titles', n0(rows.length)), kpi('In godown', n0(sum('godownQty'))), kpi('At stalls', n0(sum('stallQty')))),
        table(rows, [['Title', b => h('b', null, b.title)], ['Language', b => b.language], ['SKU', b => b.sku], ['Sold', b => n0(b.sold), 'num'], ['Sales', b => rs(b.salesPaise), 'num'], ['In godown', b => n0(b.godownQty), 'num'], ['At stalls', b => n0(b.stallQty), 'num']], { empty: 'No book found' }));
    };
    for (const e of [order, only, q]) e.addEventListener('input', draw);
    draw();
    return h('div', null, panel(null, h('div', { class: 'row' }, h('div', { class: 'grow' }, q), order, h('label', { class: 'chk' }, only, 'Only books in godown'), btn('Print or save as PDF', () => printPages('Book report ' + period(r), [paper('Book report', r, h('p', null, `${loc.selectedOptions[0].textContent} · ${BOOK_ORDERS[order.value][0]}`),
      paperKv([['Books sold', n0(sum('sold'))], ['Sales', rs(sum('salesPaise'))], ['In godown', n0(sum('godownQty'))], ['At stalls', n0(sum('stallQty'))]]), paperTable([['#'], ['Book'], ['Sold', 1], ['Sales', 1], ['Godown', 1], ['Stalls', 1]], rows.map((b, i) => [[i + 1], [`${b.title} (${b.language})`], [n0(b.sold), 1], [rs(b.salesPaise), 1], [n0(b.godownQty), 1], [n0(b.stallQty), 1]])))]), 'primary'))), out);
  }, { extra: loc });
}

// ===================== My password =====================
function passwordPanel() {
  const f = { next: inp({ type: 'password', autocomplete: 'new-password' }), again: inp({ type: 'password', autocomplete: 'new-password' }), now: inp({ type: 'password', autocomplete: 'current-password' }) };
  return panel('Password', h('div', { class: 'cols3' }, field('New password (8 or more)', f.next), field('New password again', f.again), field('Current password', f.now)),
    h('p', { class: 'muted small' }, 'Forgot the current one, or never had one? Sign out, log in with the WhatsApp code, and leave it empty.'),
    h('div', { class: 'actions' }, btn('Change password', async e => {
      if (f.next.value.length < 8) return toast('The new password needs 8 or more characters', true);
      if (f.next.value !== f.again.value) return toast('The two new passwords are not the same', true);
      if (await run(e.target, () => mutate('me/profile', { newPassword: f.next.value, currentPassword: f.now.value || undefined }), 'Password changed. Other devices have to log in again')) for (const i of Object.values(f)) i.value = '';
    }, 'primary')));
}

// ===================== Installing on a computer =====================
if ('serviceWorker' in navigator) navigator.serviceWorker.register('/admin/sw.js', { scope: '/admin/' }).catch(() => {});
let installAsk = null;
const installButtons = () => document.querySelectorAll('.installApp');
addEventListener('beforeinstallprompt', e => { e.preventDefault(); installAsk = e; installButtons().forEach(b => (b.hidden = false)); });
addEventListener('appinstalled', () => { installAsk = null; installButtons().forEach(b => (b.hidden = true)); toast('Installed. Open "BBT Admin" from your apps'); });
installButtons().forEach(b => (b.onclick = () => { installAsk?.prompt(); }));

/** A barcode moved to another title: the one it was on shows as not scanned again. */
const takeOff = (rows, c) => rows.filter(x => (x.barcodes || []).includes(c)).forEach(x => { x.barcodes = x.barcodes.filter(y => y !== c); x.repaint?.(); });

// ===================== Scan round: book first, then its title (ScanRound.kt in the app) =====================
/** Scan a book with a USB scanner (or type its number), click its title, scan the next one. Only titles of that place without a barcode are offered. */
async function scanRound(params) {
  const [locs, all] = await Promise.all([locations(), api('stock')]);
  const stock = all.filter(r => r.quantity > 0), norm = v => String(v || '').toUpperCase().replace(/[^0-9A-Z]/g, '');
  const left = id => stock.filter(r => r.location_id === id && noBarcode(r));
  const places = locs.filter(l => stock.some(r => r.location_id === l.id)).sort((a, b) => (b.kind === 'stall') - (a.kind === 'stall') || left(b.id).length - left(a.id).length);
  if (!places.length) return '';
  const place = sel(places.map(l => [l.id, l.name]), places.some(l => l.id === params.get('location')) ? params.get('location') : places[0].id);
  const scan = inp({ placeholder: 'Scan a book, or type its barcode', autocomplete: 'off' }), find = inp({ placeholder: 'Type part of the title' });
  const progress = h('p', { class: 'muted' }), note = h('p', { 'aria-live': 'polite' }), pick = h('div');
  let lang = '', code = null, moving = null, busy = false;
  const say = (...x) => note.replaceChildren(...x);
  const next = () => { code = moving = null; scan.value = find.value = ''; draw(); scan.focus(); };
  const link = async r => {
    if (busy) return;
    busy = true;
    const c = code, ok = await run(null, () => mutate('barcodes', { bookId: r.book_id, code: c, ...(moving ? { move: true } : {}) }));
    busy = false;
    if (!ok) return;
    forget('books');
    const same = stock.filter(x => x.book_id === r.book_id);
    if (moving) takeOff(stock, c);
    same.forEach(x => { x.barcodes = [...(x.barcodes || []), c]; });
    say('\u2713 ', h('b', null, `${r.title} (${r.language})`), ` is ${c}. Scan the next book. `, btn('Undo', async e => {
      if (!(await run(e.target, () => mutate('barcodes/unlink', { code: c })))) return;
      forget('books'); same.forEach(x => { x.barcodes = x.barcodes.filter(y => y !== c); }); say('Undone. Scan it again.'); next();
    }, 'ghost sm'));
    next();
  };
  function draw() {
    const here = stock.filter(r => r.location_id === place.value), rest = left(place.value);
    progress.replaceChildren(h('b', null, `${here.length - rest.length} of ${here.length}`), ' titles here have a barcode', h('progress', { max: here.length, value: here.length - rest.length, style: 'display:block;width:100%;margin-top:6px' }));
    if (!code) return pick.replaceChildren();
    const langs = [...new Set(rest.map(r => r.language))].sort();
    if (!langs.includes(lang)) lang = '';
    const words = find.value.trim().toLowerCase().split(/\s+/).filter(Boolean);
    const list = rest.filter(r => (!lang || r.language === lang) && words.every(w => r.title.toLowerCase().includes(w))).sort((a, b) => a.title.localeCompare(b.title));
    const chip = (v, t) => btn(t, () => { lang = v; draw(); }, (lang === v ? 'primary' : 'ghost') + ' sm');
    const typing = document.activeElement === find;
    pick.replaceChildren(h('h3', null, 'Which book is this?'), h('p', { class: 'muted small' }, moving ? `Barcode ${code} is now on ${moving.title} (${moving.language}), which is not at this place. Picking a book moves it.` : `New barcode ${code}. Click its title.`),
      h('div', { class: 'actions', style: 'margin:0 0 10px' }, chip('', `All ${rest.length}`), langs.map(l => chip(l, `${l} ${rest.filter(r => r.language === l).length}`)), btn('Skip this book', () => { say(''); next(); }, 'ghost sm')), find,
      h('div', { style: 'margin-top:10px' }, table(list, [['Title', r => r.title], ['Language', r => r.language], ['Books', r => n0(r.quantity), 'num'], ['Price', r => (Math.max(r.max_price_paise || 0, r.effective_price_paise || 0) > 0 ? rs(Math.max(r.max_price_paise || 0, r.effective_price_paise || 0)) : '\u2014'), 'num']], { onRow: link, empty: 'No title without a barcode matches' })));
    if (typing) find.focus();
  }
  const look = async () => {
    const c = norm(scan.value);
    if (c.length < 4) return toast('Too short for a barcode', true);
    let hit = null;
    try { hit = await api('barcodes/' + encodeURIComponent(c)); } catch (e) { if (e.status !== 404 && !/unknown barcode/i.test(e.message)) return toast(e.message, true); }
    const mine = hit && stock.find(r => r.location_id === place.value && r.book_id === hit.book_id);
    if (mine) { say('Already done: ', h('b', null, `${mine.title} (${mine.language})`)); return next(); }
    code = c; moving = hit; say(''); find.value = ''; draw(); find.focus();
  };
  scan.addEventListener('keydown', e => { if (e.key === 'Enter') look(); });
  find.addEventListener('input', draw);
  place.addEventListener('change', () => { say(''); next(); });
  draw();
  return panel('Scan round', h('p', { class: 'muted small' }, 'Scan a book, click its title, scan the next one. With a phone, use Scan round in the app: the camera stays open.'),
    h('div', { class: 'wideFind' }, field('Place', place), field('Barcode', scan)), h('div', { class: 'actions' }, btn('Find', look, 'primary')), progress, note, pick);
}

/**
 * The scan button at the end of every book in the stock list: pale = still to scan, dark = has its barcode (as in the app).
 * After a scan only this button and the count change; the list, the filters and the scroll stay.
 */
function scanButton(r, rows, changed) {
  const cell = h('span');
  const same = () => rows.filter(x => x.book_id === r.book_id);
  const paint = () => {
    const done = !noBarcode(r);
    cell.replaceChildren(h('button', { type: 'button', class: 'scanBtn' + (done ? ' done' : ''), title: done ? (r.barcodes || [])[0] || 'ISBN ' + r.isbn : 'No barcode yet', 'aria-label': `${done ? 'Has a barcode' : 'Scan barcode of'}: ${r.title}`, onclick: e => { e.stopPropagation(); open(); } }, done ? '\u2713 Scanned' : 'Scan'));
    changed();
  };
  const saved = () => { forget('books'); paint(); };
  const open = () => {
    const code = inp({ placeholder: 'Scan the book, or type its number', autocomplete: 'off' }), said = h('div'), have = h('div');
    const list = () => have.replaceChildren(...(r.barcodes || []).map(c => h('div', { class: 'row', style: 'align-items:center;margin-bottom:8px' }, h('code', { class: 'grow' }, c), btn('Remove', async e => {
      if (!(await run(e.target, () => mutate('barcodes/unlink', { code: c }), 'Barcode removed'))) return;
      same().forEach(x => { x.barcodes = x.barcodes.filter(y => y !== c); }); saved(); list();
    }, 'danger sm'))), r.isbn ? h('p', { class: 'muted small' }, `ISBN ${r.isbn} (from the catalogue)`) : '');
    const link = async (c, move, b) => {
      if (!(await run(b, () => mutate('barcodes', { bookId: r.book_id, code: c, ...(move ? { move: true } : {}) }), `${r.title}: ${c}`))) return;
      if (move) takeOff(rows, c);
      same().forEach(x => { x.barcodes = [...(x.barcodes || []), c]; }); saved(); closeDrawer(true);
    };
    const look = async () => {
      const c = code.value.toUpperCase().replace(/[^0-9A-Z]/g, '');
      if (c.length < 4) return toast('Too short for a barcode', true);
      let hit = null;
      try { hit = await api('barcodes/' + encodeURIComponent(c)); } catch (e) { if (!/unknown barcode/i.test(e.message)) return toast(e.message, true); }
      if (!hit) return link(c, false);
      if (hit.book_id === r.book_id) return said.replaceChildren(h('p', null, 'This book already has this barcode.'));
      said.replaceChildren(h('p', null, 'This barcode is on another book: ', h('b', null, `${hit.title} (${hit.language})`)), btn('Move it to this book', e => link(c, true, e.target), 'danger'));
    };
    code.addEventListener('keydown', e => { if (e.key === 'Enter') look(); });
    list();
    openDrawer(`${r.title} (${r.language})`, field('Barcode', code), h('div', { class: 'actions' }, btn('Save barcode', look, 'primary')), said, have);
    code.focus();
  };
  r.repaint = paint;
  paint();
  return cell;
}
