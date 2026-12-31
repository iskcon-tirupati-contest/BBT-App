'use strict';
// Purchases: suppliers, purchase orders with the super admin's approval, receiving with the supplier's bill, and paying.
// Same steps and rules as the Android admin (Purchasing.kt): Order → Approve → Send → Receive → Pay. Helpers are in admin.js.

const PO_STATUS = {
  draft: ['Draft', '', 'Not sent yet. Edit it, then send for approval.'], pending: ['Waiting for approval', 'warn', 'The super admin has to approve it.'],
  approved: ['Approved', 'ok', 'Print it and send it to the supplier. Receive the books when they arrive.'], rejected: ['Rejected', 'bad', 'Change it and send it again, or cancel it.'],
  receiving: ['Partly received', 'info', 'Some books have arrived. Receive the rest, or close the order.'], received: ['Received', 'ok', 'Everything has arrived.'],
  closed: ['Closed', '', 'Finished without the remaining books.'], cancelled: ['Cancelled', '', 'This order will not be used.'],
};
const PAY_METHODS = [['bank_transfer', 'Bank transfer'], ['upi', 'UPI'], ['cheque', 'Cheque'], ['cash', 'Cash'], ['razorpayx', 'RazorpayX']];
const BILL_KINDS = [['tax_invoice', 'Tax invoice'], ['bill_of_supply', 'Bill of supply'], ['invoice', 'Invoice']];
const poPill = s => pill((PO_STATUS[s] || [s])[0], (PO_STATUS[s] || [])[1]);
const isBuyer = () => ['super_admin', 'bbt_admin'].includes(S.me.role);
const godownList = async () => (await cached('dir', 'locations/directory')).filter(l => l.kind === 'godown');
const suppliers = () => cached('suppliers', 'suppliers', 20000);
const orNull = e => e.value.trim() || null;
const rupees = p => (p ? String(p / 100) : '');
const wideDrawer = () => (wideNext = true);
function percent(v) { const s = String(v).trim(); if (!s) return 0; const n = Number(s); if (!(n >= 0 && n <= 100)) throw new Error('GST % must be from 0 to 100'); return Math.round(n * 100); }
function signedRupees(v) { const s = String(v).trim(); if (!s || s === '-') return 0; const n = Number(s); if (!Number.isFinite(n) || Math.abs(n) > 100) throw new Error('Round off must be within ₹100'); return Math.round(n * 100); }
const quiet = (fn, or = 0) => { try { return fn(); } catch { return or; } };
const lineName = l => h('span', null, h('b', null, l.title), h('br'), h('span', { class: 'muted small' }, l.sub));
const subOf = l => ((l.book_id || l.bookId) ? [l.language, l.sku] : ['Other item', l.uom, l.hsn ? 'HSN ' + l.hsn : '']).filter(Boolean).join(' · ');
const same = (a, b) => (a.bookId ? a.bookId === b.bookId : !b.bookId && a.title.toLowerCase() === b.title.toLowerCase());
const wire = l => ({ ...(l.bookId ? { bookId: l.bookId } : { itemName: l.title }), uom: l.uom || 'Nos', hsn: l.hsn || undefined });
const boughtAgain = () => { forget('suppliers', 'books'); reload(); };
/** Small form that adds something which is not a book: pamphlets, bags… */
function otherItem(onAdd) {
  const f = { name: inp({ placeholder: 'Item name' }), uom: inp({ value: 'Nos', style: 'width:80px' }), hsn: inp({ placeholder: 'HSN (optional)', style: 'width:130px' }) };
  return h('details', { class: 'more' }, h('summary', null, 'Add another item (pamphlets, bags…)'), h('div', { class: 'row', style: 'margin-top:8px' }, h('div', { class: 'grow' }, f.name), f.uom, f.hsn, btn('Add item', () => {
    if (!f.name.value.trim()) return toast('Type the item name', true);
    onAdd({ bookId: null, title: f.name.value.trim(), uom: f.uom.value.trim() || 'Nos', hsn: f.hsn.value.trim(), sub: ['Other item', f.uom.value.trim(), f.hsn.value.trim() ? 'HSN ' + f.hsn.value.trim() : ''].filter(Boolean).join(' · ') });
    f.name.value = f.hsn.value = '';
  }, 'ghost')));
}

route('purchases', { label: 'Purchases', roles: ['super_admin', 'bbt_admin', 'auditor'], render: params => tabbed(params, [['overview', 'Overview'], ['orders', 'Orders'], ['suppliers', 'Suppliers'], ['payments', 'Payments']], { overview: buyOverview, orders: ordersPage, suppliers: suppliersPage, payments: paymentsPage }) });

// ===================== Overview =====================
async function buyOverview() {
  const [s, orders] = await Promise.all([api('purchasing/summary'), api('purchase-orders')]);
  badge('purchases', s.pending_approval);
  const go = t => () => (location.hash = '#/purchases?tab=' + t);
  const steps = [['Order', s.drafts, 'drafts'], ['Approve', s.pending_approval, 'waiting'], ['Send and receive', s.to_receive, 'on the way'], ['Pay', s.unpaid_bills, 'unpaid bills']];
  const list = (title, st, empty) => { const rows = orders.filter(o => st.includes(o.status)); return rows.length || empty ? panel(title, orderTable(rows.slice(0, 8), empty)) : null; };
  return h('div', null,
    isBuyer() ? h('div', { class: 'actions', style: 'margin:0 0 16px' }, btn('+ New order', () => orderForm(), 'primary'), btn('+ New supplier', () => supplierForm(), 'ghost'), btn('Record a payment', go('payments'), 'ghost')) : null,
    h('ol', { class: 'steps' }, steps.map(([l, n, sub]) => h('li', { class: n ? 'on' : null }, h('b', null, n0(n)), h('span', null, l), h('small', null, sub)))),
    h('div', { class: 'kpis' }, kpi('Still to pay', rs(s.due_paise), plural(s.unpaid_bills, 'bill'), s.due_paise > 0 ? 'alert' : 'good', go('payments')), kpi('Overdue', rs(s.overdue_paise), plural(s.overdue_bills, 'bill'), s.overdue_bills ? 'alert' : '', go('payments')),
      kpi('Paid so far', rs(s.paid_paise), `of ${rs(s.billed_paise)} billed`), kpi('Suppliers', s.suppliers, null, '', go('suppliers')), s.payouts_to_match ? kpi('Bank payments to match', s.payouts_to_match, 'From RazorpayX', 'alert', go('payments')) : null),
    list(isAdmin() ? 'Waiting for your approval' : 'Waiting for approval', ['pending']), list('Rejected: change and send again', ['rejected']), list('To receive', ['approved', 'receiving'], 'No books on the way'));
}

// ===================== Orders =====================
const orderTable = (rows, empty = 'No orders here') => table(rows, [['Order', o => h('b', null, o.po_label)], ['Status', o => poPill(o.status)], ['Supplier', o => o.supplier_name], ['Lines', o => o.line_count, 'num'],
  ['Arrived', o => `${n0(o.received_qty)} / ${n0(o.ordered_qty)}`, 'num'], ['Total', o => rs(o.total_paise), 'num'], ['Deliver by', o => (o.expected_date ? fmtDay(o.expected_date) : '')], ['Made', o => `${fmtDay(o.created_at)} · ${o.created_by_name}`]], { onRow: o => orderPage(o.id), empty });
async function ordersPage() {
  const all = await api('purchase-orders');
  const sets = { '': ['All'], draft: ['Drafts', 'draft'], pending: ['Waiting', 'pending'], approved: ['Approved', 'approved'], receiving: ['Receiving', 'receiving'], done: ['Done', 'received', 'closed'], rejected: ['Rejected', 'rejected'], cancelled: ['Cancelled', 'cancelled'] };
  const q = inp({ placeholder: 'Order number or supplier' }), chips = h('div', { class: 'chips' }), out = h('div');
  let cur = '';
  const draw = () => {
    const s = q.value.trim().toLowerCase(), is = (o, k) => !k || sets[k].slice(1).includes(o.status);
    chips.replaceChildren(...Object.entries(sets).map(([k, [l]]) => h('button', { type: 'button', class: 'chip' + (k === cur ? ' on' : ''), onclick: () => { cur = k; draw(); } }, `${l} (${all.filter(o => is(o, k)).length})`)));
    out.replaceChildren(orderTable(all.filter(o => is(o, cur) && (!s || (o.po_label + ' ' + o.supplier_name).toLowerCase().includes(s)))));
  };
  q.addEventListener('input', draw); draw();
  return h('div', null, h('div', { class: 'row', style: 'margin-bottom:12px' }, h('div', { class: 'grow' }, q), isBuyer() ? btn('+ New order', () => orderForm(), 'primary') : null), chips, out);
}
function orderPage(id) {
  wideDrawer();
  drawerLoad('Order', async () => {
    const d = await api('purchase-orders/' + id), o = d.order, st = o.status, buyer = isBuyer(), extra = d.lines.filter(l => l.quantity === 0).length;
    $('drawerTitle').textContent = `${o.po_label} · ${o.supplier_name}`;
    const act = (path, body, msg) => async e => { if (await run(e.target, () => mutate('purchase-orders/' + path, { poId: id, ...body }), msg)) { boughtAgain(); orderPage(id); } };
    const ask = (path, question, must, msg, body = {}) => e => { const note = prompt(question); if (note === null) return; if (must && !note.trim()) return toast('A reason is needed', true); act(path, { note: note.trim() || undefined, ...body }, msg)(e); };
    const goods = o.goods_paise;
    const told = [['Made by ' + o.created_by_name, o.created_at], o.submitted_at ? ['Sent for approval by ' + (o.submitted_by_name || ''), o.submitted_at] : null, o.decided_at ? [`${st === 'rejected' ? 'Rejected' : 'Approved'} by ${o.decided_by_name}${o.decision_note ? ': ' + o.decision_note : ''}`, o.decided_at] : null,
      ...d.bills.map(b => [`Received ${b.grn_label} (bill ${b.bill_no})`, b.created_at]), o.closed_at ? [`${st === 'cancelled' ? 'Cancelled' : 'Closed'} by ${o.closed_by_name || ''}${o.close_note ? ': ' + o.close_note : ''}`, o.closed_at] : null].filter(Boolean);
    return h('div', null, h('p', null, poPill(st), ' ', h('span', { class: 'muted' }, (PO_STATUS[st] || [])[2])),
      st === 'rejected' && o.decision_note ? h('p', { class: 'warnBox' }, 'Reason: ' + o.decision_note) : null,
      h('div', { class: 'actions', style: 'margin:0 0 16px' },
        st === 'pending' && isAdmin() ? [btn('Approve', act('decide', { approve: true }, `${o.po_label} approved`), 'primary'), btn('Reject', ask('decide', 'Why is this order rejected?', true, 'Order rejected', { approve: false }), 'danger')] : null,
        buyer && st === 'draft' ? btn('Send for approval', act('submit', {}, `${o.po_label} sent to the super admin`), 'primary') : null,
        buyer && ['draft', 'rejected'].includes(st) ? btn('Edit', () => orderForm(d), 'dark') : null,
        buyer && ['approved', 'receiving'].includes(st) ? btn('Receive', () => billForm(d.supplier, d), 'primary') : null,
        ['approved', 'receiving', 'received', 'closed'].includes(st) ? btn('Print or save as PDF', () => printOrder(d), 'ghost') : null,
        buyer && st === 'receiving' ? btn('Close order', ask('close', 'Why will the rest not come?', true, 'Order closed'), 'ghost') : null,
        buyer && ['draft', 'pending', 'approved', 'rejected'].includes(st) ? btn('Cancel order', ask('cancel', 'Cancel this order? You can type a reason.', false, 'Order cancelled'), 'danger') : null),
      h('div', { class: 'kpis' }, kpi('Total with GST', rs(o.total_paise), `goods ${rs(goods)} · GST ${rs(o.total_paise - goods)}`), kpi('Arrived', `${n0(o.received_qty)} / ${n0(o.ordered_qty)}`), kpi('Deliver to', o.location_name), kpi('Deliver by', o.expected_date ? fmtDay(o.expected_date) : 'Any day')),
      panel('What we ordered', table(d.lines, [['Title', l => lineName({ title: l.title, sub: subOf(l) })], ['Qty', l => (l.quantity ? `${n0(l.quantity)} ${l.uom === 'Nos' ? '' : l.uom}` : pill('not on the order', 'warn')), 'num'], ['Rate', l => rs(l.unit_cost_paise), 'num'], ['GST', l => l.tax_rate_bps / 100 + '%', 'num'], ['Arrived', l => n0(l.received_qty), 'num'], ['Damaged', l => l.damaged_qty || '', 'num']]), extra ? h('p', { class: 'muted small' }, 'Lines marked "not on the order" came with a bill.') : null, o.notes ? h('p', null, h('b', null, 'Note: '), o.notes) : null),
      d.bills.length ? panel('Bills', billTable(d.bills)) : null,
      panel('History', h('ul', { class: 'told' }, told.map(([t, at]) => h('li', null, h('b', null, t), h('small', null, fmt(at)))))));
  });
}
const billTable = bills => table(bills, [['Bill', b => h('span', null, h('b', null, b.bill_no), h('br'), h('span', { class: 'muted small' }, b.grn_label))], ['Date', b => fmtDay(b.bill_date)], ['Order', b => b.po_label || 'direct'], ['Amount', b => rs(b.amount_paise), 'num'],
  ['Still to pay', b => (b.due_paise > 0 ? h('b', { style: b.overdue ? 'color:var(--bad)' : null }, rs(b.due_paise)) : pill('paid', 'ok')), 'num'], ['Pay by', b => fmtDay(b.due_date)],
  ['', b => h('div', { class: 'actions', style: 'margin:0' }, btn('Open', () => billPage(b.id), 'ghost sm'), isBuyer() && b.due_paise > 0 ? btn('Pay', () => payForm(b.supplier_id, b.id), 'primary sm') : null)]], { empty: 'No bills yet' });

/** New order, or a draft / rejected order again. */
function orderForm(d, supplierId) {
  wideDrawer();
  drawerLoad(d ? 'Edit ' + d.order.po_label : 'New order', async () => {
    const [list, godowns, all] = await Promise.all([suppliers(), godownList(), books()]), o = d?.order;
    const sup = sel([['', 'Pick a supplier…'], ...list.filter(s => s.active || s.id === o?.supplier_id).map(s => [s.id, s.name])], o?.supplier_id || supplierId || '');
    const to = sel(godowns.map(g => [g.id, g.name]), o?.location_id), by = inp({ type: 'date', min: istDay(), value: o?.expected_date || '' }), notes = h('textarea', { rows: 2, value: o?.notes || '' }), info = h('p', { class: 'muted small' }), body = h('div'), known = h('div'), sum = h('b');
    let lines = (d?.lines || []).filter(l => l.quantity > 0).map(l => ({ bookId: l.book_id, title: l.title, sub: subOf(l), qty: l.quantity, cost: rupees(l.unit_cost_paise), tax: l.tax_rate_bps ? String(l.tax_rate_bps / 100) : '', uom: l.uom, hsn: l.hsn }));
    let theirs = [];
    const priceHint = l => { const last = theirs.find(t => t.book_id === l.bookId)?.cost_paise, p = l.bookId && all.find(b => b.id === l.bookId)?.effective_price_paise; return [last ? 'last cost ' + rs(last) : '', p > 0 ? 'sells at ' + rs(p) : ''].filter(Boolean).join(' · '); };
    const total = () => lines.reduce((n, l) => n + quiet(() => Math.round(l.qty * toPaise(l.cost || 0, true) * (10000 + percent(l.tax)) / 10000)), 0);
    const count = () => (sum.textContent = `${plural(lines.length, 'line')} · ${n0(lines.reduce((n, l) => n + (l.qty || 0), 0))} pieces · ${rs(total())} with GST`);
    const add = l => { const ex = lines.find(x => same(x, l)); if (ex) ex.qty += 1; else lines.push({ qty: 1, cost: '', tax: '', uom: 'Nos', hsn: '', ...l }); drawerDirty = true; draw(); };
    const addBook = b => add({ bookId: b.id || b.book_id, title: b.title, sub: [b.language, b.sku].filter(Boolean).join(' · '), cost: rupees(theirs.find(t => t.book_id === (b.id || b.book_id))?.cost_paise) });
    const num = (l, k, w) => inp({ inputmode: 'decimal', value: l[k], style: `width:${w}px`, 'aria-label': `${k} for ${l.title}`, oninput: e => { l[k] = k === 'qty' ? Number(e.target.value) : e.target.value; count(); } });
    const draw = () => { body.replaceChildren(table(lines, [['Book or item', lineName], ['How many', l => num(l, 'qty', 80), 'num'], ['₹ each (optional)', l => h('span', null, num(l, 'cost', 90), priceHint(l) ? h('div', { class: 'muted small' }, priceHint(l)) : null), 'num'], ['GST %', l => num(l, 'tax', 70), 'num'], ['', l => btn('Remove', () => { lines = lines.filter(x => x !== l); drawerDirty = true; draw(); }, 'danger sm')]], { empty: sup.value ? 'Add books or other items' : 'Pick the supplier first' })); count(); };
    const pickSupplier = async () => {
      const s = list.find(x => x.id === sup.value); theirs = [];
      info.textContent = s ? `${plural(s.book_count, 'book')} on their list${s.plan_lead_days != null ? ` · usually ${s.plan_lead_days} days to arrive` : ''}` : '';
      known.replaceChildren(); if (!s) return draw();
      theirs = (await run(null, () => api('suppliers/' + s.id)))?.books || [];
      if (sup.value !== s.id) return; // another supplier was picked meanwhile
      const shown = theirs.filter(b => b.active).slice(0, 60);
      known.replaceChildren(shown.length ? h('details', { class: 'more' }, h('summary', null, `Their books (${theirs.length})`), h('div', { class: 'chips' }, shown.map(b => h('button', { type: 'button', class: 'chip', onclick: () => addBook(b) }, `+ ${b.title} (${b.language}) · ${rs(b.cost_paise)} · ${n0(b.stock_qty)} in stock`)))) : '');
      draw();
    };
    sup.addEventListener('change', pickSupplier); pickSupplier(); draw();
    const ids = onceOnly();
    const save = send => async e => {
      const r = await run(e.target, async () => {
        if (!sup.value) throw new Error('Pick the supplier');
        if (!to.value) throw new Error('Add a godown first');
        if (!lines.length) throw new Error('Add at least one book or item');
        const out = lines.map(l => { if (!Number.isInteger(l.qty) || l.qty < 1) throw new Error(`How many of ${l.title}?`); return { ...wire(l), quantity: l.qty, unitCostPaise: String(l.cost).trim() ? toPaise(l.cost, true) : null, taxRateBps: percent(l.tax) }; });
        return api('purchase-orders/save', ids({ id: o?.id, supplierId: sup.value, locationId: to.value, expectedDate: by.value || null, notes: orNull(notes), lines: out }));
      }, send ? null : 'Saved as draft');
      if (!r) return;
      drawerDirty = false; // saved: if sending fails, the draft is still there
      if (send) await run(null, () => mutate('purchase-orders/submit', { poId: r.poId }), `${r.poLabel} sent to the super admin for approval`);
      boughtAgain(); orderPage(r.poId);
    };
    return guarded(h('div', null, panel('1. Who are we buying from?', h('div', { class: 'row' }, field('Supplier', sup, 'grow'), field('Deliver to', to), field('Deliver by (optional)', by)), info),
      panel('2. What, and how many?', h('div', { class: 'row', style: 'margin-bottom:10px' }, bookPicker(addBook)), known, body, newBookInline(addBook), otherItem(add), h('p', { class: 'muted small' }, `${n0(all.length)} books in the list. Leave ₹ each empty if you don't know the rate yet.`)),
      panel('3. Anything to tell the supplier?', h('div', { class: 'wide' }, notes)), h('div', { class: 'saveBar' }, sum, btn('Save draft', save(false), 'ghost'), btn('Save and send for approval', save(true), 'primary'))));
  });
}

// ===================== Bills (with an order, or direct) =====================
function billForm(supplier, order) {
  wideDrawer();
  drawerLoad(order ? `Receive ${order.order.po_label}` : `Record a bill · ${supplier.name}`, async () => {
    const godowns = await godownList(), today = istDay(), t = supplier.payment_terms_days || 0;
    const f = { kind: sel(BILL_KINDS, supplier.gstin ? 'tax_invoice' : 'bill_of_supply'), no: inp(), date: inp({ type: 'date', value: today, max: today }), got: inp({ type: 'date', value: today, max: today }), due: inp({ type: 'date' }), ref: inp(),
      by: inp({ placeholder: 'VRL, ARC…' }), lr: inp(), lrDate: inp({ type: 'date', max: today }), terms: sel([['', 'Not said'], ['paid', 'Paid by them'], ['to_pay', 'We pay (to pay)']]), eway: inp(), irn: inp(), freight: inp({ inputmode: 'decimal' }), other: inp({ inputmode: 'decimal' }), round: inp({ placeholder: '-0.50' }), amount: inp({ inputmode: 'decimal' }), notes: h('textarea', { rows: 2 }) };
    const stock = h('input', { type: 'checkbox' }), to = sel(godowns.map(g => [g.id, g.name])), body = h('div'), sums = h('div'), extras = extraRows([]);
    let lines = (order?.lines || []).filter(l => l.quantity > l.received_qty).map(l => { const left = l.quantity - l.received_qty; return { bookId: l.book_id, title: l.title, sub: `${subOf(l)} · ${n0(left)} to come`, billed: left, good: left, bad: 0, cost: rupees(l.unit_cost_paise), tax: l.tax_rate_bps ? String(l.tax_rate_bps / 100) : '', uom: l.uom, hsn: l.hsn, code: l.supplier_code || '', note: '', ordered: true }; });
    let typedAmount = false;
    const interState = supplier.state_code !== '37';
    const add = l => { if (lines.some(x => same(x, l))) return toast('Already on the list', true); lines.push({ billed: 1, good: 1, bad: 0, cost: '', tax: '', uom: 'Nos', hsn: '', code: '', note: '', ...l }); drawerDirty = true; draw(); };
    const figures = () => {
      const goods = lines.reduce((n, l) => n + l.billed * quiet(() => toPaise(l.cost || 0, true)), 0);
      const tax = f.kind.value === 'tax_invoice' ? lines.reduce((n, l) => n + Math.round(l.billed * quiet(() => toPaise(l.cost || 0, true)) * quiet(() => percent(l.tax)) / 10000), 0) : 0;
      return { goods, tax, all: goods + tax + quiet(() => toPaise(f.freight.value || 0, true)) + quiet(() => toPaise(f.other.value || 0, true)) + quiet(() => signedRupees(f.round.value)) };
    };
    const sumUp = () => {
      const { goods, tax, all } = figures(), n = k => lines.reduce((s, l) => s + (Number(l[k]) || 0), 0), short = lines.reduce((s, l) => s + Math.max(0, l.billed - l.good - l.bad), 0);
      if (!typedAmount) f.amount.value = all > 0 ? String(all / 100) : '';
      const typed = quiet(() => toPaise(f.amount.value, true), null);
      const intoStock = order || stock.checked ? `${n0(lines.filter(l => l.bookId).reduce((s, l) => s + (l.good || 0), 0))} books go into stock` : 'nothing goes into stock (old bill)';
      sums.replaceChildren(h('p', null, `On the bill ${n0(n('billed'))} · good ${n0(n('good'))}${n('bad') ? ` · damaged ${n0(n('bad'))}` : ''}${short ? ` · missing ${n0(short)}` : ''}${n('good') > n('billed') ? ` · ${n0(n('good') - n('billed'))} more than the bill` : ''} · ${intoStock}`),
        h('dl', { class: 'kv' }, h('dt', null, 'Goods'), h('dd', null, rs(goods)), tax ? (interState ? [h('dt', null, 'IGST'), h('dd', null, rs(tax))] : [h('dt', null, 'CGST'), h('dd', null, rs(Math.floor(tax / 2))), h('dt', null, 'SGST'), h('dd', null, rs(tax - Math.floor(tax / 2)))]) : null, h('dt', null, h('b', null, 'Counted total')), h('dd', null, h('b', null, rs(all)))),
        typed != null && typed !== all ? h('p', { class: 'warnBox', style: 'margin-top:12px' }, `The bill says ${rs(typed)}, counted ${rs(all)}. Check the rates and GST.`) : '');
    };
    const n = (l, k, w, text) => inp({ value: l[k], inputmode: text ? null : 'decimal', style: `width:${w}px`, 'aria-label': `${k} for ${l.title}`, oninput: e => { l[k] = ['billed', 'good', 'bad'].includes(k) ? Number(e.target.value) : e.target.value; sumUp(); } });
    const draw = () => { body.replaceChildren(table(lines, [['Book or item', lineName], ['On bill', l => n(l, 'billed', 72), 'num'], ['Good', l => n(l, 'good', 72), 'num'], ['Damaged', l => n(l, 'bad', 64), 'num'], ['₹ each', l => n(l, 'cost', 82), 'num'], f.kind.value === 'tax_invoice' ? ['GST %', l => n(l, 'tax', 62), 'num'] : null, ['Note', l => n(l, 'note', 110, true)],
      ['', l => (l.ordered ? null : btn('×', () => { lines = lines.filter(x => x !== l); drawerDirty = true; draw(); }, 'danger sm', { 'aria-label': 'Remove ' + l.title }))]].filter(Boolean), { empty: order ? 'Everything on this order has arrived. Add any extra books or items.' : 'Add the books or items on the bill' })); sumUp(); };
    f.kind.addEventListener('change', draw); stock.addEventListener('change', () => { toBox.hidden = !stock.checked; sumUp(); });
    f.amount.addEventListener('input', () => { typedAmount = !!f.amount.value.trim(); sumUp(); }); for (const x of [f.freight, f.other, f.round]) x.addEventListener('input', sumUp);
    const toBox = field('Into godown', to); toBox.hidden = true;
    const ids = onceOnly();
    const root = guarded(h('div', null,
      panel("1. The supplier's bill", h('div', { class: 'cols3' }, field('Type of bill', f.kind), field('Bill number *', f.no), field('Bill date', f.date), field('Checked in on', f.got), field(`Pay by (empty = ${t ? t + ' days after the bill' : 'on receipt'})`, f.due), field('Their order / delivery note no.', f.ref))),
      panel('2. Count what arrived', h('p', { class: 'muted small' }, 'On bill = what the paper says. Good = counted in good condition. Damaged = torn or wet, not added to stock.'), h('div', { class: 'row', style: 'margin-bottom:10px' }, bookPicker(b => add({ bookId: b.id, title: b.title, sub: `${b.language} · ${b.sku}` }), 'Add a book from the bill…')), body, otherItem(add),
        order ? null : h('div', { class: 'row', style: 'margin-top:12px' }, h('label', { class: 'chk' }, stock, 'Add these books to godown stock (leave off for old bills: those books are already counted)'), toBox)),
      h('section', { class: 'panel' }, h('details', { class: 'more' }, h('summary', null, '3. Transport and other details (optional)'), h('div', { class: 'cols3', style: 'margin-top:12px' }, field('Sent by', f.by), field('LR / docket no.', f.lr), field('LR date', f.lrDate), field('Freight', f.terms), field('e-Way bill no.', f.eway), field('IRN (e-invoice)', f.irn)), h('h3', { style: 'margin-top:14px' }, 'Anything else on the bill'), extras.node)),
      panel('4. Check the total', h('div', { class: 'cols3' }, field('Freight (₹)', f.freight), field('Other (₹)', f.other), field('Round off (₹)', f.round)), h('div', { style: 'margin:14px 0' }, sums), h('div', { class: 'cols2' }, field('Bill total as on the paper (₹) *', f.amount), field('Note', f.notes))),
      h('div', { class: 'saveBar' }, btn('Save bill', async e => {
        const r = await run(e.target, async () => {
          if (!f.no.value.trim()) throw new Error('Type the bill number');
          if (!f.date.value) throw new Error('Type the bill date');
          if (!f.amount.value.trim()) throw new Error('Type the bill total');
          const out = lines.filter(l => l.billed || l.good || l.bad).map(l => {
            if (['billed', 'good', 'bad'].some(k => !Number.isInteger(l[k]) || l[k] < 0)) throw new Error(`Check the counts for ${l.title}`);
            return { ...wire(l), billedQty: l.billed, receivedQty: l.good, damagedQty: l.bad, unitCostPaise: toPaise(l.cost || 0, true), taxRateBps: percent(l.tax), supplierCode: l.code || null, note: l.note.trim() || null };
          });
          if (!out.length) throw new Error('Add the books or items that arrived');
          const head = { billNo: f.no.value.trim(), billDate: f.date.value, receivedOn: f.got.value || null, dueDate: f.due.value || null, invoiceType: f.kind.value, supplierRef: orNull(f.ref), transporter: orNull(f.by), lrNo: orNull(f.lr), lrDate: f.lrDate.value || null, freightTerms: f.terms.value || null, ewayBillNo: orNull(f.eway), irn: orNull(f.irn),
            freightPaise: toPaise(f.freight.value || 0, true), otherPaise: toPaise(f.other.value || 0, true), roundOffPaise: signedRupees(f.round.value), amountPaise: toPaise(f.amount.value, true), notes: orNull(f.notes), extra: extras.values(), lines: out };
          return order ? api('purchase-orders/receive', ids({ ...head, poId: order.order.id })) : api('purchase-bills/direct', ids({ ...head, supplierId: supplier.id, addToStock: stock.checked, locationId: stock.checked ? to.value : null }));
        }, x => `${x.grnLabel} saved${x.unitsAdded ? `: ${n0(x.unitsAdded)} good copies added to stock` : ''}`);
        if (r) { boughtAgain(); billPage(r.billId); }
      }, 'primary'))));
    draw();
    return root;
  });
}
function billPage(id) {
  wideDrawer();
  drawerLoad('Bill', async () => {
    const d = await api('purchase-bills/' + id), b = d.bill, kv = rows => h('dl', { class: 'kv' }, rows.filter(([, v]) => v != null && v !== '').flatMap(([k, v]) => [h('dt', null, k), h('dd', null, v)])), money = p => (p ? rs(p) : null);
    $('drawerTitle').textContent = `Bill ${b.bill_no} · ${d.supplier.name}`;
    return h('div', null, h('div', { class: 'actions', style: 'margin:0 0 16px' }, isBuyer() && b.due_paise > 0 ? btn('Pay this bill', () => payForm(b.supplier_id, id), 'primary') : pill(b.due_paise > 0 ? rs(b.due_paise) + ' to pay' : 'paid', b.due_paise > 0 ? 'warn' : 'ok'), btn('Print 3 copies or save as PDF', () => printBill(d), 'ghost'), d.order ? btn('Open the order', () => orderPage(d.order.id), 'ghost') : null),
      h('div', { class: 'cols2' }, panel(b.grn_label, kv([['Type', BILL_KINDS.find(k => k[0] === b.invoice_type)?.[1]], ['Bill date', fmtDay(b.bill_date)], ['Checked in', `${fmtDay(b.received_on)} by ${b.created_by_name}`], ['Pay by', fmtDay(b.due_date)], ['Order', b.po_label || 'No order (direct bill)'], ['Godown', b.add_to_stock ? b.location_name : 'Not added to stock'], ['Sent by', b.transporter], ['LR no.', b.lr_no], ['LR date', b.lr_date ? fmtDay(b.lr_date) : null], ['Freight', { paid: 'Paid by them', to_pay: 'We pay' }[b.freight_terms]], ['e-Way bill', b.eway_bill_no], ['IRN', b.irn], ['Their ref', b.supplier_ref], ...(b.extra || []).map(x => [x.label, x.value])])),
        panel('Amount', kv([['Goods', rs(b.goods_paise)], ['IGST', money(b.igst_paise)], ['CGST', money(b.cgst_paise)], ['SGST', money(b.sgst_paise)], ['Freight', money(b.freight_paise)], ['Other', money(b.other_paise)], ['Round off', money(b.round_off_paise)], ['Bill total', h('b', null, rs(b.amount_paise))], ['Paid', rs(b.paid_paise)], ['Still to pay', h('b', null, rs(b.due_paise))]]), b.notes ? h('p', null, b.notes) : null)),
      panel('What came', table(b.lines, [['Title', l => lineName({ title: l.title, sub: subOf(l) })], ['On bill', l => n0(l.billedQty), 'num'], ['Good', l => n0(l.receivedQty), 'num'], ['Damaged', l => l.damagedQty || '', 'num'], ['Missing', l => Math.max(0, l.billedQty - l.receivedQty - l.damagedQty) || '', 'num'], ['Rate', l => rs(l.unitCostPaise), 'num'], ['GST', l => l.taxRateBps / 100 + '%', 'num'], ['Note', l => l.note]])));
  });
}

// ===================== Suppliers =====================
async function suppliersPage() {
  forget('suppliers');
  const all = await suppliers(), q = inp({ placeholder: 'Search supplier, person, phone or GSTIN' }), out = h('div');
  const draw = () => { const s = q.value.trim().toLowerCase(); out.replaceChildren(table(all.filter(x => !s || [x.name, x.group_name, x.contact_person, x.phone, x.gstin].some(v => String(v || '').toLowerCase().includes(s))), [['Supplier', x => h('span', null, h('b', null, x.name), x.active ? null : [' ', pill('switched off', 'bad')])], ['Phone', x => x.phone], ['Books', x => n0(x.book_count), 'num'], ['Open orders', x => x.open_orders || '', 'num'], ['Usually arrives', x => (x.plan_lead_days != null ? x.plan_lead_days + ' days' : '')],
    ['Billed', x => rs(x.billed_paise), 'num'], ['Still to pay', x => (x.due_paise > 0 ? h('b', { style: x.overdue_paise ? 'color:var(--bad)' : null }, rs(x.due_paise)) : ''), 'num']], { onRow: x => supplierPage(x.id), empty: 'No suppliers yet' })); };
  q.addEventListener('input', draw); draw();
  return h('div', null, h('div', { class: 'row', style: 'margin-bottom:12px' }, h('div', { class: 'grow' }, q), isBuyer() ? btn('+ New supplier', () => supplierForm(), 'primary') : null), out);
}
function supplierPage(id, tab = 'books') {
  wideDrawer();
  drawerLoad('Supplier', async () => {
    const d = await api('suppliers/' + id), s = d.supplier, buyer = isBuyer();
    $('drawerTitle').textContent = s.name;
    const cost = inp({ inputmode: 'decimal', placeholder: '₹ each', style: 'width:100px' }), code = inp({ placeholder: 'Their code (optional)', style: 'width:150px' }), chosen = h('b', null, 'No book chosen');
    let book = null;
    const kv = (title, rows) => { const r = rows.filter(([, v]) => v); return r.length ? panel(title, h('dl', { class: 'kv' }, r.flatMap(([k, v]) => [h('dt', null, k), h('dd', null, v)]))) : null; };
    const body = {
      books: () => h('div', null, table(d.books, [['Title', b => h('span', null, h('b', null, b.title), ' ', h('span', { class: 'muted small' }, `${b.language} · ${b.sku}`))], ['Their code', b => b.supplier_code], ['Cost', b => (b.cost_paise ? rs(b.cost_paise) : ''), 'num'], ['Our stock', b => n0(b.stock_qty), 'num'], ['', b => (buyer ? btn('Remove', async e => { if (confirm(`Take ${b.title} off this supplier's list?`) && await run(e.target, () => mutate('suppliers/books/remove', { supplierId: id, bookId: b.book_id }), 'Removed')) { forget('suppliers'); supplierPage(id); } }, 'danger sm') : null)]], { empty: 'No books on their list yet. Orders and bills add them by themselves.' }),
        buyer && s.active ? h('div', { class: 'row', style: 'margin-top:12px' }, bookPicker(b => { book = b; chosen.textContent = `${b.title} (${b.language})`; }, 'Add a book, or change its cost…'), chosen, cost, code, btn('Save', async e => { if (!book) return toast('Choose a book first', true); if (await run(e.target, async () => mutate('suppliers/books', { supplierId: id, lines: [{ bookId: book.id, costPaise: cost.value.trim() ? toPaise(cost.value, true) : null, supplierCode: orNull(code) }] }), 'Saved')) { forget('suppliers'); supplierPage(id); } })) : null),
      orders: () => orderTable(d.orders, 'No orders yet'),
      bills: () => billTable(d.bills),
      payments: () => paymentTable(d.payments, id),
      details: () => h('div', { class: 'cols2' }, kv('Contact', [['Group', s.group_name], ['Person', s.contact_person], ['Phone', s.phone], ['Email', s.email], ['Website', s.website], ['Address', s.address ? h('span', { style: 'white-space:pre-wrap' }, s.address) : null], ['Notes', s.notes]]),
        kv('GST and registrations', [['GSTIN', s.gstin], ['State', s.state_name], ['PAN', s.pan], ['MSME', s.msme_no], ['LUT', s.lut_no], ...(s.extra || []).map(x => [x.label, x.value])]), kv('Bank', [['Name', s.bank_account_name], ['Account', s.bank_account_number], ['IFSC', s.bank_ifsc], ['Bank', s.bank_name], ['Branch', s.bank_branch], ['UPI', s.upi_id]]),
        kv('Buying from them', [['Supplies', { books: 'Books', other: 'Other goods', both: 'Books and other goods' }[s.supplies]], ['Pay within', s.payment_terms_days ? s.payment_terms_days + ' days' : 'On receipt'], ['Our estimate', s.lead_time_days != null ? s.lead_time_days + ' days to arrive' : null], ['Learned from orders', s.learned_lead_days != null ? s.learned_lead_days + ' days' : null]])),
    };
    return h('div', null, h('div', { class: 'actions', style: 'margin:0 0 16px' }, s.active ? null : pill('switched off', 'bad'), buyer && s.active ? [btn('+ New order', () => orderForm(null, id), 'primary'), btn('Record a bill', () => billForm(s, null), 'ghost'), btn('Pay', () => payForm(id), 'ghost')] : null, buyer ? btn('Edit', () => supplierForm(s), 'ghost') : null),
      h('div', { class: 'kpis' }, kpi('Still to pay', rs(s.due_paise), s.overdue_paise ? rs(s.overdue_paise) + ' overdue' : null, s.due_paise > 0 ? 'alert' : 'good'), kpi('Billed', rs(s.billed_paise), plural(s.deliveries, 'bill')), kpi('Paid', rs(s.paid_paise)), kpi('On order', rs(s.open_order_paise), plural(s.open_orders, 'order'))),
      tabs([['books', `Books (${d.books.length})`], ['orders', `Orders (${d.orders.length})`], ['bills', `Bills (${d.bills.length})`], ['payments', `Payments (${d.payments.length})`], ['details', 'Details']], tab, k => supplierPage(id, k)), body[tab]());
  });
}
/** Name and value pairs for anything special on this supplier's papers. */
function extraRows(start) {
  const rows = start.map(x => ({ ...x })), box = h('div');
  const draw = () => box.replaceChildren(...rows.map(x => h('div', { class: 'row', style: 'margin-bottom:8px' }, inp({ value: x.label, placeholder: 'Name', 'aria-label': 'Name', oninput: e => (x.label = e.target.value) }), h('div', { class: 'grow' }, inp({ value: x.value, placeholder: 'Value', 'aria-label': 'Value', style: 'width:100%', oninput: e => (x.value = e.target.value) })), btn('×', () => { rows.splice(rows.indexOf(x), 1); draw(); }, 'danger sm', { 'aria-label': 'Remove' }))));
  draw();
  return { node: h('div', null, box, btn('+ Add a detail', () => { rows.push({ label: '', value: '' }); draw(); }, 'ghost sm')), values: () => rows.map(x => ({ label: x.label.trim(), value: x.value.trim() })).filter(x => x.label && x.value) };
}
const SUPPLIER_FORM = [['Who they are', [['name', 'name', 'Supplier name *'], ['group_name', 'groupName', 'Group'], ['contact_person', 'contactPerson', 'Contact person'], ['phone', 'phone', 'Phone'], ['email', 'email', 'Email'], ['website', 'website', 'Website'], ['address', 'address', 'Address', true]]],
  ['GST and registrations', [['gstin', 'gstin', 'GSTIN (15 characters)'], ['pan', 'pan', 'PAN (filled from the GSTIN)'], ['msme_no', 'msmeNo', 'MSME / Udyam no.'], ['lut_no', 'lutNo', 'LUT no.']]],
  ['Bank, for paying them', [['bank_account_name', 'bankAccountName', 'Account holder'], ['bank_account_number', 'bankAccountNumber', 'Account number'], ['bank_ifsc', 'bankIfsc', 'IFSC'], ['bank_name', 'bankName', 'Bank'], ['bank_branch', 'bankBranch', 'Branch'], ['upi_id', 'upiId', 'UPI ID']]]];
function supplierForm(s) {
  wideDrawer();
  const f = {}, days = v => { if (!v.trim()) return null; const n = Number(v); if (!Number.isInteger(n) || n < 0 || n > 365) throw new Error('Days must be from 0 to 365'); return n; };
  for (const [, fields] of SUPPLIER_FORM) for (const [col, key, , area] of fields) f[key] = area ? h('textarea', { rows: 2, value: s?.[col] || '' }) : inp({ value: s?.[col] || '', autocomplete: 'off' });
  const kind = sel([['books', 'Books'], ['other', 'Other goods'], ['both', 'Both']], s?.supplies || 'books'), terms = inp({ inputmode: 'numeric', value: s?.payment_terms_days ?? '' }), lead = inp({ inputmode: 'numeric', value: s?.lead_time_days ?? '' }), notes = h('textarea', { rows: 2, value: s?.notes || '' }), active = h('input', { type: 'checkbox', checked: s ? s.active : true }), extras = extraRows(s?.extra || []), ids = onceOnly();
  openDrawer(s ? 'Edit ' + s.name : 'New supplier', guarded(h('div', null, SUPPLIER_FORM.map(([title, fields]) => panel(title, h('div', { class: 'cols3' }, fields.map(([, key, label]) => field(label, f[key]))))),
    panel('Buying from them', h('div', { class: 'cols3' }, field('They supply', kind), field('Pay within (days, 0 = on receipt)', terms), field('Usually arrives in (days)', lead)), h('div', { class: 'cols2', style: 'margin-top:12px' }, field('Notes', notes), h('label', { class: 'chk' }, active, 'We buy from them'))),
    panel('Special details on their bills', extras.node),
    h('div', { class: 'saveBar' }, btn('Save supplier', async e => {
      const r = await run(e.target, async () => {
        if (!f.name.value.trim()) throw new Error('Type the supplier name');
        return api('suppliers/save', ids({ id: s?.id, ...Object.fromEntries(Object.entries(f).map(([k, x]) => [k, x.value.trim()])), stateCode: s?.state_code || undefined, supplies: kind.value, paymentTermsDays: days(terms.value) ?? 0, leadTimeDays: days(lead.value), notes: notes.value.trim(), active: active.checked, extra: extras.values() }));
      }, 'Supplier saved');
      if (r) { boughtAgain(); supplierPage(r.supplierId, s ? 'details' : 'books'); }
    }, 'primary')))));
}

// ===================== Payments =====================
const paymentTable = (rows, supplierId) => table(rows, [['Paid on', p => fmtDay(p.paid_on)], supplierId ? null : ['Supplier', p => p.supplier_name], ['Amount', p => (p.voided_at ? h('s', null, rs(p.amount_paise)) : h('b', null, rs(p.amount_paise))), 'num'], ['How', p => (PAY_METHODS.find(m => m[0] === p.method) || [])[1]], ['Reference', p => p.reference], ['Bill', p => p.bill_no || 'any'], ['By', p => p.created_by_name || 'RazorpayX'],
  ['', p => (p.voided_at ? h('span', null, pill('cancelled', 'bad'), ' ', p.void_reason) : supplierId && isBuyer() ? btn('Cancel', async e => { const why = prompt(`Why is this payment of ${rs(p.amount_paise)} cancelled? It stays in the list, crossed out.`); if (why === null) return; if (!why.trim()) return toast('A reason is needed', true); if (await run(e.target, () => mutate('supplier-payments/void', { paymentId: p.id, reason: why.trim() }), 'Payment cancelled')) { boughtAgain(); supplierPage(supplierId, 'payments'); } }, 'danger sm') : p.notes)]].filter(Boolean), { empty: 'No payments yet' });
async function paymentsPage() {
  forget('suppliers');
  const [all, payments, payouts] = await Promise.all([suppliers(), api('supplier-payments'), api('bank-payouts')]);
  const owed = all.filter(s => s.due_paise > 0).sort((a, b) => b.due_paise - a.due_paise), match = payouts.filter(p => p.status === 'processed' && !p.payment_id && !p.ignored);
  return h('div', null, h('div', { class: 'kpis' }, kpi('Still to pay', rs(owed.reduce((n, s) => n + s.due_paise, 0)), plural(owed.length, 'supplier'), owed.length ? 'alert' : 'good'), kpi('Overdue', rs(owed.reduce((n, s) => n + s.overdue_paise, 0)))),
    match.length ? panel(`Bank payments to match (${match.length})`, h('p', { class: 'muted small' }, 'RazorpayX told us money left the BBT account. Say which supplier it was for.'), table(match, [['When', p => fmt(p.received_at)], ['Amount', p => h('b', null, rs(p.amount_paise)), 'num'], ['To', p => p.beneficiary], ['UTR', p => p.utr], ['', p => {
      if (!isBuyer()) return null;
      const s = sel([['', 'Which supplier?'], ...all.map(x => [x.id, x.name])]);
      return h('div', { class: 'actions', style: 'margin:0' }, s, btn('Match', async e => { if (!s.value) return toast('Pick the supplier', true); if (await run(e.target, () => mutate('bank-payouts/match', { payoutId: p.payout_id, supplierId: s.value }), 'Payment linked')) boughtAgain(); }, 'primary sm'), btn('Not a supplier', async e => { if (confirm('This payment was not for a supplier?') && await run(e.target, () => mutate('bank-payouts/match', { payoutId: p.payout_id, ignore: true }), 'Taken off the list')) boughtAgain(); }, 'ghost sm'));
    }]])) : null,
    panel('Who we owe', table(owed, [['Supplier', s => h('b', null, s.name)], ['Billed', s => rs(s.billed_paise), 'num'], ['Paid', s => rs(s.paid_paise), 'num'], ['Overdue', s => (s.overdue_paise ? h('b', { style: 'color:var(--bad)' }, rs(s.overdue_paise)) : ''), 'num'], ['Still to pay', s => h('b', null, rs(s.due_paise)), 'num'], ['', s => (isBuyer() ? btn('Pay', e => { e.stopPropagation(); payForm(s.id); }, 'primary sm') : null)]], { empty: 'Nothing to pay', onRow: s => supplierPage(s.id, 'bills') })),
    panel('Recent payments', paymentTable(payments.slice(0, 100))));
}
/** Writes down a payment that was already made. No money moves from here. */
function payForm(supplierId, billId) {
  drawerLoad('Pay supplier', async () => {
    const d = await api('suppliers/' + supplierId), s = d.supplier, open = d.bills.filter(b => b.due_paise > 0), ids = onceOnly();
    $('drawerTitle').textContent = 'Record a payment · ' + s.name;
    const bill = sel([['', `Any bill · ${rs(s.due_paise)} due`], ...open.map(b => [b.id, `${b.bill_no} · ${rs(b.due_paise)} due`])], billId || ''), amount = inp({ inputmode: 'decimal' }), on = inp({ type: 'date', value: istDay(), max: istDay() }), how = sel(PAY_METHODS, 'bank_transfer'), ref = inp(), notes = inp(), advance = h('input', { type: 'checkbox' });
    const due = () => (bill.value ? open.find(b => b.id === bill.value).due_paise : Math.max(0, s.due_paise)), advBox = h('label', { class: 'chk' }, advance, 'This is an advance: more than is due');
    const check = () => { const p = quiet(() => toPaise(amount.value), 0); advBox.hidden = !(p > due()); refBox.firstChild.textContent = how.value === 'cheque' ? 'Cheque number *' : how.value === 'cash' ? 'Reference (optional)' : 'UTR / reference number *'; };
    const refBox = field('UTR / reference number *', ref);
    bill.addEventListener('change', () => { amount.value = rupees(due()); advance.checked = false; check(); }); amount.addEventListener('input', check); how.addEventListener('change', check);
    amount.value = rupees(due()); check();
    return guarded(h('div', null, h('p', { class: 'muted' }, 'Pay from the bank as always, then write it down here. This page does not move any money.'),
      s.bank_account_number || s.upi_id ? panel('Pay to', h('dl', { class: 'kv' }, [['Name', s.bank_account_name], ['Account', s.bank_account_number], ['IFSC', s.bank_ifsc], ['UPI', s.upi_id]].filter(x => x[1]).flatMap(([k, v]) => [h('dt', null, k), h('dd', null, v)]))) : null,
      panel(null, h('div', { class: 'cols2' }, field('For which bill?', bill), field('Amount (₹) *', amount), field('Paid on', on), field('How was it paid?', how), refBox, field('Note', notes)), h('div', { class: 'actions' }, advBox),
        h('div', { class: 'actions' }, btn('Save payment', async e => {
          const r = await run(e.target, async () => {
            const p = toPaise(amount.value);
            if (p > due() && !advance.checked) throw new Error(`Only ${rs(due())} is due. Tick "advance" if you paid more`);
            if (how.value !== 'cash' && !ref.value.trim()) throw new Error('Type the UTR, cheque or reference number');
            return api('supplier-payments', ids({ supplierId, billId: bill.value || null, amountPaise: p, paidOn: on.value, method: how.value, reference: orNull(ref), notes: orNull(notes), advance: advance.checked }));
          }, 'Payment saved');
          if (r) { boughtAgain(); supplierPage(supplierId, 'payments'); }
        }, 'primary')))));
  });
}

// ===================== Printing =====================
// The browser's print window prints on paper or saves a PDF. Same content as the PDFs of the Android app.
const PRINT_CSS = `.shots{display:flex;flex-wrap:wrap;gap:8px;margin:6px 0}.shot{width:76px}.shot img{width:76px;height:100px;object-fit:cover;border-radius:4px;display:block}.shot small{font-size:9px}.keep{break-inside:avoid}.graph{display:flex;align-items:end;gap:2px;height:80px;border-bottom:1px solid #999;margin-bottom:10px}.graph i{flex:1;background:#d98a1e;-webkit-print-color-adjust:exact;print-color-adjust:exact}*{box-sizing:border-box}body{font:13px/1.45 "Segoe UI",Roboto,"Noto Sans","Noto Sans Telugu",sans-serif;color:#161b2c;margin:0}section{padding:10mm 6mm;page-break-after:always}section:last-child{page-break-after:auto}
h1{font:700 24px Georgia,serif;margin:0;color:#13244a}.top{display:flex;justify-content:space-between;border-bottom:3px solid #c9a24e;padding-bottom:10px;margin-bottom:14px}.top p{margin:2px 0;text-align:right}.two{display:grid;grid-template-columns:1fr 1fr;gap:18px;margin-bottom:14px}h2{font-size:12px;text-transform:uppercase;letter-spacing:.08em;color:#9a7629;margin:0 0 3px}pre{font:inherit;white-space:pre-wrap;margin:0}
table{width:100%;border-collapse:collapse}th{background:#13244a;color:#fff;text-align:left;font-size:11px;-webkit-print-color-adjust:exact;print-color-adjust:exact}th,td{padding:5px 7px;border-bottom:1px solid #ddd;vertical-align:top}tr{break-inside:avoid}.n{text-align:right}.tot{margin:12px 0 0 auto;width:270px}.tot td{padding:3px 7px}.big td{font-weight:700;font-size:15px;border-top:2px solid #13244a}.sign{display:flex;justify-content:space-between;margin-top:22mm}.sign span{border-top:1px solid #333;padding:4px 18px}@page{size:A4;margin:8mm}`;
function printPages(title, pages) {
  const w = window.open('', '_blank');
  if (!w) return toast('The browser blocked the print window. Allow pop-ups for this page', true);
  w.document.title = title;
  w.document.head.append(h('meta', { charset: 'utf-8' }), h('style', null, PRINT_CSS));
  // Pages can be a promise (photos are fetched first); the window opens at once, or the browser would block it.
  w.document.body.append(h('p', null, 'Preparing…'));
  Promise.resolve(pages).then(async list => {
    w.document.body.replaceChildren(...list);
    await Promise.all([...w.document.images].map(i => i.decode().catch(() => {})));
    setTimeout(() => { w.focus(); w.print(); }, 300);
  }).catch(e => { w.close(); toast(e.message, true); });
}
const cells = (tag, list) => h('tr', null, list.map(([v, num]) => h(tag, { class: num ? 'n' : null }, v ?? '')));
const party = s => [s.name, s.address, [s.phone, s.email].filter(Boolean).join(' · '), s.gstin ? 'GSTIN ' + s.gstin : ''].filter(Boolean).join('\n');
const totals = rows => h('table', { class: 'tot' }, rows.filter(r => r[1] != null).map(([k, v, big]) => h('tr', { class: big ? 'big' : null }, h('td', null, k), h('td', { class: 'n' }, v))));
function printOrder(d) {
  const o = d.order, lines = d.lines.filter(l => l.quantity > 0);
  printPages(o.po_label + ' ' + o.supplier_name, [h('section', null,
    h('div', { class: 'top' }, h('div', null, h('h1', null, 'BBT Tirupati'), h('b', null, 'Purchase order')), h('div', null, h('p', null, h('b', null, o.po_label)), h('p', null, 'Order date: ' + fmtDay(o.created_at)), o.expected_date ? h('p', null, 'Please deliver by: ' + fmtDay(o.expected_date)) : null, o.decided_at ? h('p', null, `Approved by ${o.decided_by_name} on ${fmtDay(o.decided_at)}`) : null)),
    h('div', { class: 'two' }, h('div', null, h('h2', null, 'Supplier'), h('pre', null, party(d.supplier))), h('div', null, h('h2', null, 'Deliver to'), h('pre', null, 'ISKCON Tirupati\n' + o.location_name))),
    h('table', null, cells('th', [['#'], ['Book / item'], ['Qty', 1], ['Rate', 1], ['GST', 1], ['Amount', 1]]), lines.map((l, i) => cells('td', [[i + 1], [h('span', null, h('b', null, l.title), l.language ? ` (${l.language})` : '', h('br'), h('small', null, [l.supplier_code, l.hsn ? 'HSN ' + l.hsn : ''].filter(Boolean).join(' · ')))], [`${n0(l.quantity)}${l.uom && l.uom !== 'Nos' ? ' ' + l.uom : ''}`, 1], [rs(l.unit_cost_paise), 1], [l.tax_rate_bps / 100 + '%', 1], [rs(l.quantity * l.unit_cost_paise), 1]]))),
    totals([['Goods', rs(o.goods_paise)], ['GST', rs(o.total_paise - o.goods_paise)], ['Total', rs(o.total_paise), true]]), h('p', null, `${plural(lines.length, 'line')} · ${n0(o.ordered_qty)} pieces`), o.notes ? h('p', null, 'Notes: ' + o.notes) : null,
    h('p', null, `Please send the bill with the goods and quote ${o.po_label} on it. Our GSTIN: 37AAATI0017P2ZL.`), h('div', { class: 'sign' }, h('i'), h('span', null, 'Authorised signature')))]);
}
function printBill(d) {
  const b = d.bill, money = p => (p ? rs(p) : null), counted = b.goods_paise + b.igst_paise + b.cgst_paise + b.sgst_paise + b.freight_paise + b.other_paise + b.round_off_paise;
  printPages(b.grn_label + ' ' + d.supplier.name, ['BBT copy', 'Security copy', 'Accounts copy'].map(copy => h('section', null,
    h('div', { class: 'top' }, h('div', null, h('h1', null, 'BBT Tirupati'), h('b', null, 'Goods received note')), h('div', null, h('p', null, h('b', null, `${b.grn_label} · ${copy}`)), h('p', null, `Checked in ${fmtDay(b.received_on)} by ${b.created_by_name}`), h('p', null, 'Pay by ' + fmtDay(b.due_date)))),
    h('div', { class: 'two' }, h('div', null, h('h2', null, 'Supplier'), h('pre', null, party(d.supplier) + (copy === 'Accounts copy' && d.supplier.bank_account_number ? `\n${d.supplier.bank_name || 'Bank'} ${d.supplier.bank_account_number} · ${d.supplier.bank_ifsc || ''}` : ''))),
      h('div', null, h('h2', null, BILL_KINDS.find(k => k[0] === b.invoice_type)?.[1] || 'Bill'), h('pre', null, [`No. ${b.bill_no} dated ${fmtDay(b.bill_date)}`, b.po_label ? 'Order ' + b.po_label : 'No order (direct bill)', [b.transporter, b.lr_no ? 'LR ' + b.lr_no : '', b.lr_date ? fmtDay(b.lr_date) : '', { paid: 'freight paid', to_pay: 'freight to pay' }[b.freight_terms]].filter(Boolean).join(' · '), ...(b.extra || []).map(x => `${x.label}: ${x.value}`)].filter(Boolean).join('\n')))),
    h('table', null, cells('th', [['#'], ['Book / item'], ['On bill', 1], ['Good', 1], ['Damaged', 1], ['Rate', 1], ['GST', 1], ['Amount', 1]]), b.lines.map((l, i) => cells('td', [[i + 1], [h('span', null, h('b', null, l.title), l.language ? ` (${l.language})` : '', l.note ? [h('br'), h('small', null, l.note)] : null)], [n0(l.billedQty), 1], [n0(l.receivedQty), 1], [l.damagedQty || '', 1], [rs(l.unitCostPaise), 1], [l.taxRateBps / 100 + '%', 1], [rs(l.billedQty * l.unitCostPaise), 1]]))),
    totals([['Goods', rs(b.goods_paise)], ['IGST', money(b.igst_paise)], ['CGST', money(b.cgst_paise)], ['SGST', money(b.sgst_paise)], ['Freight', money(b.freight_paise)], ['Other', money(b.other_paise)], ['Round off', money(b.round_off_paise)], ['Bill amount', rs(b.amount_paise), true]]),
    counted !== b.amount_paise ? h('p', null, `Counted value ${rs(counted)} differs from the bill amount`) : null, h('p', null, b.add_to_stock ? `Good copies added to stock: ${n0(b.lines.filter(l => l.bookId).reduce((n, l) => n + l.receivedQty, 0))}` : 'Old bill: not added to stock'), b.notes ? h('p', null, 'Notes: ' + b.notes) : null,
    h('div', { class: 'sign' }, h('span', null, 'Received by (BBT)'), h('span', null, 'Checked by (Security)'), h('span', null, 'Accounts')))));
}
