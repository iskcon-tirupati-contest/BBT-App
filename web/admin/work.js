'use strict';
// Allocate (stalls, staff, summary, attendance, restock), notifications and My profile. Same rules as the Android admin
// (AdminShiftsTab.kt, AdminRestock.kt, AdminAttendance.kt, Notifications.kt, MyProfile.kt). Helpers are in admin.js.

const plural = (n, one, many = one + 's') => `${n0(n)} ${n === 1 ? one : many}`;
/** Adds a requestId that stays the same while the form is the same, so pressing twice after a network error never saves twice. */
function onceOnly() {
  let last, id;
  return body => { const j = JSON.stringify(body); if (j !== last) { last = j; id = uuid(); } return { ...body, requestId: id }; };
}

// ===================== Allocate =====================
const DAY_SHIFTS = { morning: { label: 'Morning', range: '8:00 am to 2:00 pm', start: '08:00', end: '14:00', hours: [6, 11] }, evening: { label: 'Evening', range: '2:00 pm to 8:00 pm', start: '14:00', end: '20:00', hours: [12, 17] } };
const PER_STALL = 2; // Auto Allocate fills every stall up to this many
const A = { day: '', shift: 'morning' };
const istClock = (day, t) => `${day}T${t}:00+05:30`;
const istHour = iso => new Date(new Date(iso).getTime() + 19800000).getUTCHours();
const shiftDay = s => (/^\d{4}-\d{2}-\d{2}$/.test(s.business_date) ? s.business_date : new Date(new Date(s.business_date).getTime() + 19800000).toISOString().slice(0, 10));
const inShift = (s, k) => { const x = istHour(s.starts_at), [a, b] = DAY_SHIFTS[k].hours; return x >= a && x <= b; };
const nameOf = w => w.full_name || w.display_name || w.username;
const addDays = (day, n) => new Date(Date.parse(day) + n * 864e5).toISOString().slice(0, 10);

async function allocateData() {
  const [shifts, locs, staff] = await Promise.all([api('shifts'), locations(), staffList()]);
  const stalls = locs.filter(l => l.kind === 'stall').sort((a, b) => a.name.localeCompare(b.name));
  const workers = staff.filter(w => w.active && ['seller', 'stall_manager'].includes(w.role)).sort((a, b) => nameOf(a).localeCompare(nameOf(b)));
  const label = id => { const w = staff.find(x => x.id === id); return w ? nameOf(w) : 'Staff'; };
  const tiles = (k, day = A.day) => stalls.map(l => {
    const shift = shifts.find(s => s.location_id === l.id && shiftDay(s) === day && inShift(s, k) && s.status !== 'cancelled');
    return { id: l.id, name: l.name, shift, members: shift?.member_ids || [] };
  });
  return { shifts, stalls, workers, tiles, label };
}
const saveStall = (stallId, staffIds, day = A.day, k = A.shift) => mutate('shifts/allocate', { locationId: stallId, businessDate: day, startsAt: istClock(day, DAY_SHIFTS[k].start), endsAt: istClock(day, DAY_SHIFTS[k].end), staffIds });

/** Day chooser, the two shift cards and, below the content, the counts with Auto Allocate and Copy Yesterday. */
async function allocateFrame(content, { shiftCards = true, strip = true } = {}) {
  A.day ||= istDay();
  const d = await allocateData(), past = A.day < istDay(), admin = canAllocate();
  const go = day => { if (/^\d{4}-\d{2}-\d{2}$/.test(day)) { A.day = day; reload(); } };
  const day = inp({ type: 'date', value: A.day, onchange: e => go(e.target.value) });
  const tiles = d.tiles(A.shift), busy = new Set(tiles.flatMap(t => t.members)), free = d.workers.filter(w => !busy.has(w.id));
  const plan = (title, items, nothing) => {
    if (!items.length) return openDrawer(title, h('div', { class: 'empty' }, nothing));
    openDrawer(title, panel(`${DAY_SHIFTS[A.shift].label} · ${fmtDay(A.day)}`, table(items, [['Stall', p => h('b', null, p.tile.name)], ['Will be added', p => p.added.map(d.label).join(', ')]]),
      title === 'Copy Yesterday' ? h('p', { class: 'muted small' }, 'Only empty stalls are filled. Stalls that already have staff stay as they are.') : null,
      h('div', { class: 'actions' }, btn(`Allocate ${items.reduce((s, p) => s + p.added.length, 0)}`, async e => {
        const ok = await run(e.target, async () => { for (const p of items) await saveStall(p.tile.id, [...p.tile.members, ...p.added]); return true; }, `Saved ${plural(items.length, 'stall')}`);
        forget('staff'); if (ok) closeDrawer(true); reload();
      }, 'primary'))));
  };
  const canPlan = admin && !past;
  return h('div', null, strip ? await extensionInbox() : null,
    panel(null, h('div', { class: 'row' }, btn('◀', () => go(addDays(A.day, -1)), 'ghost', { 'aria-label': 'Day before' }), field('Day', day), btn('▶', () => go(addDays(A.day, 1)), 'ghost', { 'aria-label': 'Next day' }),
      A.day === istDay() ? pill('Today', 'ok') : btn('Today', () => go(istDay()), 'ghost'), past ? pill('View only: this day is over', 'warn') : null)),
    shiftCards ? h('div', { class: 'shiftCards' }, Object.entries(DAY_SHIFTS).map(([k, s]) => h('button', { type: 'button', class: 'shiftCard ' + k + (k === A.shift ? ' on' : ''), 'aria-pressed': String(k === A.shift), onclick: () => { A.shift = k; reload(); } },
      h('b', null, `${s.label} shift`), h('span', null, s.range), h('em', null, `${plural(d.tiles(k).reduce((n, t) => n + t.members.length, 0), 'person', 'people')}`)))) : null,
    await content(d, tiles, free, past),
    strip ? h('div', { class: 'strip' }, h('span', null, h('b', null, d.stalls.length), ' stalls'), h('span', null, h('b', null, busy.size), ' allocated'), h('span', null, h('b', null, free.length), ' unallocated'),
      canPlan ? btn('Auto Allocate', () => {
        const pool = [...free], items = [];
        for (const tile of [...tiles].sort((a, b) => a.members.length - b.members.length)) {
          const added = [];
          if (tile.shift && !['scheduled', 'open'].includes(tile.shift.status)) continue;
          while (tile.members.length + added.length < PER_STALL && pool.length) { const i = Math.max(0, pool.findIndex(w => w.location_ids.includes(tile.id))); added.push(pool.splice(i, 1)[0].id); }
          if (added.length) items.push({ tile, added });
        }
        plan('Auto Allocate', items, `Nothing to do: every stall already has ${PER_STALL} or more, or nobody is free.`);
      }, 'dark') : null,
      canPlan ? btn('Copy Yesterday', () => {
        const taken = new Set(busy), active = new Set(d.workers.map(w => w.id)), before = d.tiles(A.shift, addDays(A.day, -1));
        const items = tiles.filter(t => !t.members.length && (!t.shift || ['scheduled', 'open'].includes(t.shift.status))).map(tile => {
          const added = (before.find(b => b.id === tile.id)?.members || []).filter(id => active.has(id) && !taken.has(id));
          added.forEach(id => taken.add(id));
          return { tile, added };
        }).filter(p => p.added.length);
        plan('Copy Yesterday', items, `Nothing to copy: the ${DAY_SHIFTS[A.shift].label.toLowerCase()} shift of the day before had nobody for the empty stalls, or those people are already busy.`);
      }, 'primary') : null) : null);
}

/** One stall: who works there in this shift. */
function stallAllocDrawer(d, stallId, past) {
  const tiles = d.tiles(A.shift), tile = tiles.find(t => t.id === stallId), open = !tile.shift || ['scheduled', 'open'].includes(tile.shift.status), editable = canAllocate() && !past && open;
  const elsewhere = new Map(tiles.filter(t => t.id !== stallId).flatMap(t => t.members.map(id => [id, t.name])));
  let draft = [...tile.members], filter = 'free';
  const q = inp({ placeholder: 'Search name, mobile or code' }), box = h('div'), chips = h('div', { class: 'chips' }), list = h('div', { class: 'people' });
  const changed = () => { drawerDirty = draft.join() !== tile.members.join(); draw(); };
  const linked = w => w.location_ids.includes(stallId);
  const draw = () => {
    box.replaceChildren(draft.length ? h('div', { class: 'chips' }, draft.map(id => h('span', { class: 'person' }, d.label(id), editable ? h('button', { type: 'button', 'aria-label': 'Remove ' + d.label(id), onclick: () => { draft = draft.filter(x => x !== id); changed(); } }, '×') : null))) : h('p', { class: 'muted' }, 'Nobody yet'));
    if (!editable) return;
    const s = q.value.trim().toLowerCase();
    const all = d.workers.filter(w => !draft.includes(w.id) && (!s || [nameOf(w), w.username, w.mobile, w.employee_code].some(v => String(v || '').toLowerCase().includes(s))));
    const free = all.filter(w => !elsewhere.has(w.id)), known = free.filter(linked), show = { free, known, all }[filter];
    chips.replaceChildren(...[['free', `Available (${free.length})`], ['known', `Worked already (${known.length})`], ['all', `All (${all.length})`]].map(([k, l]) => h('button', { type: 'button', class: 'chip' + (k === filter ? ' on' : ''), onclick: () => { filter = k; draw(); } }, l)));
    list.replaceChildren(...(show.length ? [...show].sort((a, b) => elsewhere.has(a.id) - elsewhere.has(b.id) || linked(b) - linked(a)).map(w => h('button', { type: 'button', class: 'personRow', disabled: elsewhere.has(w.id), onclick: () => { draft.push(w.id); changed(); } },
      photoCircle(nameOf(w), isAdmin() && w.photo_id ? 'staff/documents/' + w.photo_id : null, null, true), h('span', null, h('b', null, nameOf(w)), h('small', null, elsewhere.has(w.id) ? 'At ' + elsewhere.get(w.id) + ' in this shift' : linked(w) ? 'Worked here already' : ROLES[w.role])), elsewhere.has(w.id) ? null : h('em', null, '+ Add')))
      : [h('p', { class: 'muted' }, s ? 'No matching staff' : 'Everyone free is already assigned')]));
  };
  q.addEventListener('input', draw);
  openDrawer(tile.name,
    h('p', null, `${DAY_SHIFTS[A.shift].label} shift · ${fmtDay(A.day)} `, tile.shift ? statusPill(tile.shift.status) : null),
    past || !open ? h('p', { class: 'warnBox' }, past ? 'This day is over. The allocation is kept as history.' : 'This shift is closed and cannot be changed.') : null,
    panel('Assigned', box, editable ? h('div', { class: 'actions' }, btn('Save', async e => {
      const ids = [...draft];
      if (!ids.length && tile.members.length && !confirm(`Leave ${tile.name} without staff in this shift?`)) return;
      if (await run(e.target, () => saveStall(stallId, ids), ids.length ? `Saved ${tile.name}: ${ids.map(d.label).join(', ')}` : `${tile.name} is now empty`)) { forget('staff'); closeDrawer(true); reload(); }
    }, 'primary')) : null),
    editable ? panel('Add staff', q, chips, list) : null);
  draw();
}

route('allocate', { label: 'Allocate', title: 'Allocate staff', roles: ['super_admin', 'auditor', 'allocation_manager'], render: params => {
  if (params.get('day')) A.day = params.get('day');
  return tabbed(params, [['stalls', 'Stalls'], ['staff', 'Staff'], ['summary', 'Summary'], ...(S.me.role === 'allocation_manager' ? [] : [['attendance', 'Attendance'], ['restock', 'Restock'], ['roster', 'Shift list'], ['incentives', 'Incentives']])], {
    stalls: () => allocateFrame((d, tiles, _free, past) => (tiles.length ? h('div', { class: 'stallGrid' }, tiles.map(t => h('button', { type: 'button', class: 'stallTile ' + (t.members.length ? 'ok' : 'empty_'), onclick: () => stallAllocDrawer(d, t.id, past) },
      h('b', null, t.name), t.shift?.status === 'open' ? pill('live', 'ok') : t.members.length ? pill(plural(t.members.length, 'person', 'people'), 'info') : pill('unallocated', 'bad'),
      h('small', null, t.members.length ? t.members.map(d.label).join(', ') : 'Nobody yet')))) : h('div', { class: 'empty' }, 'No active stalls yet. Add them under Stalls.'))),
    staff: () => allocateFrame((d, tiles, free, past) => {
      const at = d.workers.filter(w => !free.includes(w)).map(w => ({ w, t: tiles.find(t => t.members.includes(w.id)) }));
      return h('div', { class: 'cols2' }, panel(`Unallocated (${free.length})`, table(free, [['Name', w => h('b', null, nameOf(w))], ['Role', w => ROLES[w.role]], ['Stalls they know', w => w.location_names.join(', ')]], { empty: 'Everyone has a stall' })),
        panel(`Allocated (${at.length})`, table(at, [['Name', x => h('b', null, nameOf(x.w))], ['Stall', x => x.t.name]], { empty: 'Nobody yet', onRow: x => stallAllocDrawer(d, x.t.id, past) })));
    }),
    summary: () => allocateFrame(d => { const m = d.tiles('morning'), e = d.tiles('evening'), who = t => (t.members.length ? t.members.map(d.label).join(', ') : h('span', { class: 'muted' }, 'nobody'));
      return table(m, [['Stall', t => h('b', null, t.name)], ['Morning', who], ['Evening', t => who(e.find(x => x.id === t.id))]]); }, { shiftCards: false }),
    attendance: () => allocateFrame(() => attendanceBoard(), { strip: false }),
    restock: () => restockBoard(),
    roster: () => allocateFrame(d => {
      const rows = d.shifts.filter(s => shiftDay(s) === A.day);
      return h('div', null, h('p', { class: 'muted' }, 'Every shift of the day, also cancelled ones. Open one to change its staff, or to open or close it for a stall that cannot.'), table(rows, [['Stall', s => h('b', null, s.location_name)], ['Time', s => `${time(s.starts_at)} – ${time(s.ends_at)}`], ['Status', s => statusPill(s.status)], ['Staff', s => (s.member_names || []).join(', ')]], { onRow: shiftDrawer, empty: 'No shifts on this day' }));
    }, { shiftCards: false, strip: false }),
    incentives: () => shiftIncentives(),
  });
} });

// ===================== Attendance =====================
const clockGap = c => (c.deviceTime ? Math.round((new Date(c.deviceTime) - new Date(c.at)) / 60000) : 0);
async function attendanceBoard() {
  const r = await api('attendance?date=' + A.day), rows = r.rows.filter(x => (istHour(x.startsAt) < 14) === (A.shift === 'morning'));
  const count = st => rows.filter(x => x.status === st).length;
  return h('div', null, h('div', { class: 'kpis' }, kpi('Present', count('present'), null, 'good'), kpi('On duty', count('on_duty')), kpi('Absent', count('absent'), null, count('absent') ? 'alert' : ''), kpi('Did not close', count('absent_not_closed'), null, count('absent_not_closed') ? 'alert' : ''), kpi('Not yet', count('not_yet'))),
    table(rows, [['Stall', x => x.locationName], ['Staff', x => h('b', null, x.staffName)], ['Shift', x => `${time(x.startsAt)} – ${time(x.endsAt)}`], ['Status', x => statusPill(x.status)],
      ['In', x => (x.checkin ? `${time(x.checkin.at)}${x.lateMinutes ? ` (${x.lateMinutes} min late)` : ''}` : '')], ['Out', x => (x.checkout ? time(x.checkout.at) + (x.checkout.byOther ? ' (by other)' : '') : '')],
      ['Worked', x => (x.workedMinutes != null ? `${Math.floor(x.workedMinutes / 60)}h ${x.workedMinutes % 60}m` : '')], ['Extra (approved)', x => (x.extraMinutes ? minutesText(x.extraMinutes) : x.approvedMinutes ? `up to ${minutesText(x.approvedMinutes)}` : '')]],
    { onRow: x => openDrawer(`${x.staffName} · ${x.locationName}`, h('div', { class: 'cols2' }, ...[['Check-in', x.checkin], ['Check-out', x.checkout]].map(([t, c]) => panel(t, c ? h('div', null,
      c.photoId ? h('div', { class: 'photos' }, authImg('attendance/photo/' + c.photoId, t)) : null,
      h('dl', { class: 'kv' }, h('dt', null, 'Time'), h('dd', null, fmt(c.at)), h('dt', null, 'Distance'), h('dd', null, c.distanceM != null ? `${Math.round(c.distanceM)} m from the stall` : 'Stall not pinned'), h('dt', null, 'GPS accuracy'), h('dd', null, c.accuracyM != null ? `${Math.round(c.accuracyM)} m` : '—')),
      Math.abs(clockGap(c)) >= 5 ? h('p', { class: 'warnBox' }, `The phone's clock was ${Math.abs(clockGap(c))} minutes ${clockGap(c) > 0 ? 'ahead' : 'behind'}. The time above is the server's.`) : null) : h('p', { class: 'muted' }, 'Not recorded'))))),
    empty: 'No shifts in this part of the day' }));
}

// ===================== Shift list and incentives =====================
function shiftDrawer(s) {
  drawerLoad(`${s.location_name} · ${fmtDay(shiftDay(s))}`, async () => {
    const workers = (await staffList()).filter(w => w.active && ['seller', 'stall_manager'].includes(w.role) && w.location_ids.includes(s.location_id));
    const boxes = workers.map(w => ({ w, b: h('input', { type: 'checkbox', checked: (s.member_ids || []).includes(w.id) }) }));
    const cash = inp({ inputmode: 'decimal', placeholder: '₹' }), upi = inp({ inputmode: 'decimal', placeholder: '₹' }), notes = inp(), admin = isAdmin();
    const after = () => { closeDrawer(true); reload(); };
    const exp = s.status === 'open' ? await api('attendance/expected/' + s.id).catch(() => null) : null;
    return h('div', null, h('p', null, statusPill(s.status), ` ${time(s.starts_at)} – ${time(s.ends_at)}`), h('p', null, (s.member_names || []).join(', ') || 'Nobody on this shift'),
      ['scheduled', 'open'].includes(s.status) && admin ? panel('Who is on this shift', h('div', { class: 'actions' }, boxes.map(({ w, b }) => h('label', { class: 'chk' }, b, nameOf(w)))),
        h('div', { class: 'actions' }, btn('Save staff', async e => { if (await run(e.target, () => mutate('shifts/members', { shiftId: s.id, staffIds: boxes.filter(x => x.b.checked).map(x => x.w.id) }), 'Staff updated')) after(); }))) : null,
      s.status === 'scheduled' && admin ? panel('Open the shift', h('p', { class: 'muted small' }, 'Normally staff open their own shift with a photo at the stall. Use this only if needed.'), btn('Open shift now', async e => { if (await run(e.target, () => mutate('shifts/open', { shiftId: s.id }), 'Shift opened')) after(); }, 'primary')) : null,
      s.status === 'open' && admin ? panel('Close the shift', exp ? h('p', null, `Expected: cash ${rs(exp.expectedCashPaise)} · UPI ${rs(exp.expectedUpiPaise)}`) : null,
        h('div', { class: 'row' }, field('Cash counted (₹)', cash), field('UPI shown on phone (₹)', upi), field('Notes', notes, 'grow')),
        h('div', { class: 'actions' }, btn('Close shift', async e => { if (await run(e.target, async () => mutate('shifts/close', { shiftId: s.id, countedCashPaise: toPaise(cash.value, true), declaredUpiPaise: toPaise(upi.value, true), notes: notes.value.trim() || undefined }), 'Shift closed')) after(); }, 'danger'))) : null,
      s.status === 'closed' && admin ? panel('Incentives', btn('Approve incentives for this shift', async e => { if (await run(e.target, () => mutate('incentives/approve', { shiftId: s.id }), r => `Approved ${r.approved}`)) after(); }, 'primary')) : null);
  });
}
async function shiftIncentives() {
  const [rows, locs, staff] = await Promise.all([api('incentives'), locations(), staffList()]);
  const rate = inp({ inputmode: 'decimal', placeholder: 'e.g. 4' }), from = inp({ type: 'date', value: istDay() });
  const who = id => { const s = staff.find(x => x.id === id); return s ? nameOf(s) : '—'; };
  return h('div', null, isAdmin() ? panel('Default incentive rate for new shifts', h('div', { class: 'row' }, field('Rate %', rate), field('From', from), btn('Set rate', async e => {
    const n = Number(rate.value);
    if (!rate.value.trim() || !(n >= 0 && n <= 100)) return toast('Type a rate from 0 to 100', true);
    await run(e.target, () => mutate('incentive-rules', { rateBps: Math.round(n * 100), effectiveFrom: from.value }), 'Rate saved');
  }, 'primary'))) : null,
  table(rows.slice(0, 300), [['Day', r => fmtDay(r.business_date)], ['Stall', r => locName(locs, r.location_id)], ['Staff', r => who(r.staff_id)], ['Sales credit', r => rs(r.sales_credit_paise), 'num'], ['Incentive', r => rs(r.incentive_paise), 'num'], ['', r => (r.approved_at ? pill('approved', 'ok') : pill('to approve', 'warn'))]], { empty: 'No closed shifts yet' }));
}

// ===================== Restock and tickets =====================
const SOLVED = { godown: 'Back in the godown', stall: 'Found at the stall', lost: 'Written off' };
async function restockBoard() {
  const b = await api('restocks'), open = b.tickets.filter(t => t.status === 'open'), solved = b.tickets.filter(t => t.status !== 'open'), admin = isAdmin();
  badge('allocate', b.pending.length + open.length);
  const sold = r => r.lines.reduce((n, l) => n + l.sold, 0);
  const list = t => (t.lines || []).map(l => h('div', null, h('b', null, l.title), ` (${l.language}) `, l.missing ? pill(`${l.missing} missing`, 'bad') : null, ' ', l.damaged ? pill(`${l.damaged} damaged`, 'warn') : null));
  return h('div', null,
    h('div', { class: 'kpis' }, kpi('Stalls to pack', b.pending.length, 'for the next day', b.pending.length ? 'alert' : 'good'), kpi('Books sold', n0(b.pending.reduce((n, r) => n + sold(r), 0)), 'to send again'), kpi('Open tickets', open.length, 'missing or damaged', open.length ? 'alert' : 'good')),
    open.length ? panel('Tickets from stalls', h('div', { class: 'cardGrid' }, open.map(t => h('div', { class: 'miniCard bad' }, h('b', null, t.locationName), h('small', null, `Pack #${t.challanNo} · ${t.raisedBy} · ${fmt(t.createdAt)}`), list(t), t.note ? h('p', null, `“${t.note}”`) : null,
      admin ? h('div', { class: 'actions' }, btn('Solve', () => ticketDrawer(t), 'primary')) : null)))) : null,
    panel('Pack for the next day', b.pending.length ? h('div', { class: 'cardGrid' }, b.pending.map(r => h('div', { class: 'miniCard' }, h('b', null, r.locationName), h('small', null, `${fmtDay(r.businessDate)} · sold ${plural(sold(r), 'book')}, ${plural(r.lines.length, 'title')}`),
      r.stallClosed ? pill('stall closed', 'ok') : pill('still selling: the list can grow', 'warn'), admin ? h('div', { class: 'actions' }, btn('Pack', () => packDrawer(r.id), 'primary')) : null))) : h('div', { class: 'empty' }, 'Nothing to pack. A stall comes here when its shift closes.')),
    panel('Packed lately', table(b.packed, [['Pack', p => '#' + p.challanNo], ['Stall', p => h('b', null, p.locationName)], ['For sales of', p => fmtDay(p.businessDate)], ['Books', p => n0(p.units), 'num'], ['Packed', p => fmt(p.packedAt)], ['', p => ({ ticket: pill('ticket', 'bad'), waiting: pill('waiting for the stall', 'warn'), checked: pill('checked', 'ok') })[p.status]]], { empty: 'Nothing packed yet' })),
    solved.length ? panel('Solved tickets', table(solved, [['Pack', t => '#' + t.challanNo], ['Stall', t => t.locationName], ['Books', list], ['How', t => SOLVED[t.resolution]], ['Note', t => t.resolveNote], ['When', t => fmt(t.resolvedAt)]])) : null);
}
function ticketDrawer(t) {
  const missing = (t.lines || []).reduce((n, l) => n + l.missing, 0), note = h('textarea', { rows: 2, placeholder: 'Note (optional)' });
  let how = missing ? '' : 'lost';
  const pick = [['godown', 'Back to godown', 'They never left the godown. The count goes back there.'], ['stall', 'Found at the stall', 'The stall has them. The count goes to the stall.'], ['lost', 'Lost', 'Written off. The books leave the stock.']];
  const choices = h('div', { class: 'cardGrid' });
  const draw = () => choices.replaceChildren(...pick.map(([k, l, s]) => h('button', { type: 'button', class: 'miniCard pick' + (how === k ? ' on' : ''), 'aria-pressed': String(how === k), onclick: () => { how = k; draw(); } }, h('b', null, l), h('small', null, s))));
  draw();
  openDrawer(`Ticket · ${t.locationName}`,
    panel(`Pack #${t.challanNo}`, table(t.lines || [], [['Title', l => l.title], ['Language', l => l.language], ['Missing', l => l.missing, 'num'], ['Damaged', l => l.damaged, 'num']]), t.note ? h('p', null, `${t.raisedBy}: “${t.note}”`) : null),
    panel(missing ? `Where are the ${plural(missing, 'missing book')}?` : 'Damaged books', missing ? choices : h('p', null, 'Damaged books are written off. Close the ticket when you have seen them.'), h('div', { class: 'wide', style: 'margin-top:12px' }, note),
      h('div', { class: 'actions' }, btn('Solve ticket', async e => {
        if (!how) return toast('Choose where the missing books are', true);
        if (await run(e.target, () => mutate('stock-tickets/resolve', { ticketId: t.id, resolution: how, note: note.value.trim() || undefined }), 'Ticket solved')) { forget('books'); closeDrawer(true); reload(); }
      }, 'primary'))));
}
function packDrawer(id) {
  drawerLoad('Pack', async () => {
    const [board, locs, stock] = await Promise.all([api('restocks'), locations(), api('stock')]);
    const r = board.pending.find(x => x.id === id);
    if (!r) throw new Error('This stall is already packed');
    $('drawerTitle').textContent = 'Pack for ' + r.locationName;
    const have = (g, bookId) => stock.find(s => s.location_id === g && s.book_id === bookId)?.quantity || 0;
    const total = g => stock.filter(s => s.location_id === g).reduce((n, s) => n + s.quantity, 0);
    const godowns = locs.filter(l => l.kind === 'godown').sort((a, b) => total(b.id) - total(a.id));
    if (!godowns.length) throw new Error('Add a godown first');
    const from = sel(godowns.map(g => [g.id, g.name]), godowns[0].id), body = h('div'), foot = h('b');
    let lines = r.lines.map(l => ({ ...l, qty: Math.min(l.sold, have(from.value, l.bookId)) }));
    const check = () => {
      const units = lines.reduce((n, l) => n + (Number(l.qty) || 0), 0), over = lines.find(l => Number(l.qty) > have(from.value, l.bookId));
      foot.textContent = over ? `Only ${n0(have(from.value, over.bookId))} of ${over.title} in this godown` : `${plural(units, 'book')}, ${plural(lines.filter(l => l.qty > 0).length, 'title')}`;
      foot.style.color = over ? 'var(--bad)' : '';
    };
    const draw = () => { body.replaceChildren(table(lines, [['Title', l => h('span', null, h('b', null, l.title), ' ', h('span', { class: 'muted small' }, l.language))], ['Sold', l => l.sold || 'added', 'num'], ['In godown', l => { const n = have(from.value, l.bookId); return n < l.sold ? h('b', { style: 'color:var(--bad)' }, n0(n)) : n0(n); }, 'num'],
      ['Pack', l => inp({ type: 'number', min: 0, value: l.qty, style: 'width:84px', 'aria-label': 'Pack ' + l.title, oninput: e => { l.qty = Number(e.target.value); check(); } }), 'num'], ['', l => btn('Remove', () => { lines = lines.filter(x => x !== l); drawerDirty = true; draw(); }, 'danger sm')]], { empty: 'No books in the pack. Add one above.' })); check(); };
    from.addEventListener('change', draw); draw();
    const revision = r.revision, done = () => { forget('books'); closeDrawer(true); reload(); }, ids = onceOnly();
    return guarded(h('div', null, r.stallClosed ? null : h('p', { class: 'warnBox' }, 'This stall still has a shift today. If it sells more, the list grows and you will be asked to open it again.'),
      panel(null, h('div', { class: 'row', style: 'margin-bottom:12px' }, godowns.length > 1 ? field('From godown', from) : h('span', null, 'From ', h('b', null, godowns[0].name)), bookPicker(b => { if (lines.some(l => l.bookId === b.id)) return toast('Already in the pack', true); lines.unshift({ bookId: b.id, title: b.title, language: b.language, sold: 0, qty: 1 }); drawerDirty = true; draw(); }, 'Add another book from the godown…')), body,
        h('div', { class: 'actions', style: 'align-items:center' }, foot, btn('Pack and send', async e => {
          const send = lines.filter(l => l.qty !== 0);
          if (!send.length) return toast('Add at least one book', true);
          if (send.some(l => !Number.isInteger(l.qty) || l.qty < 0)) return toast('Check the numbers', true);
          if (send.some(l => l.qty > have(from.value, l.bookId))) return toast('More than the godown has', true);
          const p = await run(e.target, () => api('restocks/pack', ids({ restockId: id, revision, sourceId: from.value, lines: send.map(l => ({ bookId: l.bookId, quantity: l.qty })) })), p => `Pack #${p.challanNo} sent to ${r.locationName}`);
          if (p) done(); else reload();
        }, 'primary'), btn('Nothing to pack', async e => {
          if (confirm("Remove this list? These books won't be suggested again.") && await run(e.target, () => mutate('restocks/skip', { restockId: id, revision }), 'Removed from the restock list')) done();
        }, 'ghost')))));
  });
}

// ===================== Notifications =====================
const TARGET_PAGE = { reports: 'reports?tab=stalls', approvals: 'staff?tab=approvals', restock: 'allocate?tab=restock', shifts: 'allocate', purchases: 'purchases', orders: 'orders', challans: 'inventory?tab=challans', stock: 'inventory?tab=challans', pay: 'payroll', profile: 'profile' };
const bellCount = n => { const e = $('bellCount'); e.textContent = n > 99 ? '99+' : n; e.hidden = !n; };
let watchTimer, lastWork = '';
/** Once a minute: the bell, the red numbers, and the open page when a new restock, ticket or order came in. */
function watchNotifications() {
  clearInterval(watchTimer);
  const look = async () => {
    if (!S.me || document.hidden) return;
    try {
      bellCount((await api('me/notifications')).unread);
      let now = '';
      if (canSee('allocate') && S.me.role !== 'allocation_manager') { const b = await api('restocks'), t = b.tickets.filter(x => x.status === 'open'), more = isAdmin() ? await api('extensions?status=pending') : []; badge('allocate', b.pending.length + t.length + more.length); now += more.map(x => x.id).join() + '|' + b.pending.map(r => r.id + r.revision).join() + '|' + t.map(x => x.id).join(); }
      if (canSee('purchases')) { const p = await api('purchasing/summary'); badge('purchases', p.pending_approval); now += '|' + [p.drafts, p.pending_approval, p.to_receive, p.payouts_to_match].join(); }
      const typing = ['INPUT', 'TEXTAREA', 'SELECT'].includes(document.activeElement?.tagName);
      if (lastWork && now !== lastWork && !typing && !$('drawer').classList.contains('open') && (currentRoute === 'home' || location.hash.includes('tab=restock') || (currentRoute === 'purchases' && !location.hash.includes('tab=suppliers')))) reload();
      lastWork = now;
    } catch { /* no network: try again in a minute */ }
  };
  lastWork = '';
  look();
  watchTimer = setInterval(look, 60000);
}
function notificationsDrawer() {
  drawerLoad('Notifications', async () => {
    const r = await api('me/notifications');
    if (r.unread && r.items.length) { api('me/notifications/read', { upTo: r.items[0].id }).then(() => bellCount(0)).catch(() => {}); }
    if (!r.items.length) return h('div', { class: 'empty' }, 'No messages in the last 60 days');
    const today = istDay(), dayOf = iso => new Date(new Date(iso).getTime() + 19800000).toISOString().slice(0, 10);
    const out = h('div');
    let last = '';
    for (const n of r.items) {
      const d = dayOf(n.createdAt), page = TARGET_PAGE[n.target], to = page && canSee(page.split('?')[0]) ? page : null;
      if (d !== last) out.append(h('h3', { style: 'margin-top:14px' }, d === today ? 'Today' : d === istDay(-1) ? 'Yesterday' : fmtDay(d)));
      last = d;
      out.append(h('button', { type: 'button', class: 'note' + (n.read ? '' : ' new'), onclick: () => { if (!to) return; closeDrawer(true); if (location.hash === '#/' + to) reload(); else location.hash = '#/' + to; } }, h('span', null, h('b', null, n.title), h('p', null, n.body)), h('small', null, time(n.createdAt))));
    }
    return out;
  });
}
$('bell').onclick = notificationsDrawer;

// ===================== My profile =====================
const OPEN_FIELDS = new Set(['maritalStatus', 'dependentsCount', 'presentAddress', 'altMobile', 'bloodGroup', 'twoWheeler']); // can be changed even after the admin verified
route('profile', { label: 'Profile', title: 'My profile', render: async () => {
  const d = await api('me/profile'), p = d.profile, photo = d.documents.find(x => x.kind === 'photo'), boss = isAdmin();
  const setPhoto = async (file, name) => { if (d.verified) throw new Error('Your photo is locked. Ask the admin to unlock your profile'); await mutate('staff/documents', { kind: 'photo', name, file }); toast('Photo saved'); reload(); };
  const head = h('div', { class: 'who' }, photoCircle(nameOf(p), photo ? 'staff/documents/' + photo.id : null, setPhoto), h('div', null, h('b', null, nameOf(p)), h('div', { class: 'muted' }, `@${S.me.username}`), pill(ROLES[S.me.realRole || S.me.role] || S.me.role, 'gold'), ' ', boss ? null : d.verified ? pill('verified and locked', 'ok') : pill('not verified yet', 'warn')));
  const save = async (e, body) => { const r = await run(e.target, () => mutate('me/profile', body), 'Profile saved'); if (r) { S.me.displayName = r.displayName; $('meName').textContent = r.displayName; forget('staff'); reload(); } };
  if (boss) {
    const f = { fullName: inp({ value: p.full_name || '' }), mobile: inp({ value: p.mobile || '', inputmode: 'tel' }), dob: inp({ type: 'date', value: p.date_of_birth || '' }), now: inp({ type: 'password', autocomplete: 'current-password' }) };
    return h('div', null, head, panel('My details', h('div', { class: 'cols3' }, field('Name *', f.fullName), field('Mobile * (WhatsApp, also for login)', f.mobile), field('Date of birth (optional)', f.dob)),
      h('div', { class: 'cols3', style: 'margin-top:12px' }, field('Current password (only to change the mobile number)', f.now)),
      h('div', { class: 'actions' }, btn('Save', e => {
        save(e, { fullName: f.fullName.value.trim(), mobile: f.mobile.value.trim(), dateOfBirth: f.dob.value || null, currentPassword: f.now.value || undefined });
      }, 'primary'))), passwordPanel());
  }
  const form = profileInputs(p), before = form.values();
  return h('div', null, head, d.verified ? h('p', { class: 'warnBox' }, 'The admin has checked your details. You can still change your address, other mobile, blood group, marital status, dependents and two-wheeler. For the rest, ask the admin to unlock your profile.') : null,
    panel('My details', form.node, h('div', { class: 'actions' }, btn('Save', e => {
      const v = form.values(), body = Object.fromEntries(Object.entries(v).filter(([k, x]) => x !== before[k]));
      if (!Object.keys(body).length) return toast('Nothing was changed');
      if (d.verified && Object.keys(body).some(k => !OPEN_FIELDS.has(k))) return toast('One of these details is locked. Ask the admin to unlock your profile', true);
      save(e, body);
    }, 'primary'))), docsPanel(d, undefined, reload, true), passwordPanel());
} });
