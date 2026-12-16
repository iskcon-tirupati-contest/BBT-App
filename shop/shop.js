'use strict';
// BBT Tirupati Book Store: single-page storefront on the shared BBT API (/api/shop/*).
// Routes (hash): #/  #/books?q=&lang=&sort=&page=&stock=1&featured=1  #/book/:id  #/checkout  #/order/:id  #/track  #/page/:name

// ---- store details shown on Contact / policy pages (edit before go-live) ----
const STORE = {
  name: 'BBT Tirupati Book Store',
  org: 'ISKCON Tirupati',
  address: 'ISKCON Sri Radha Govinda Mandir, Hare Krishna Road, Tirupati, Andhra Pradesh 517507',
  phone: '',   // e.g. '+91 877 000 0000'
  email: '',   // e.g. 'books@iskcontirupati.org'
  hours: 'Monday to Saturday, 10 am to 6 pm',
  dispatchDays: '2 working days',
  deliveryDays: '4 to 8 working days',
};

// ---------- tiny helpers ----------
const $ = id => document.getElementById(id);
function h(tag, attrs, ...kids) {
  const n = document.createElement(tag);
  if (attrs) for (const [k, v] of Object.entries(attrs)) {
    if (v == null || v === false) continue;
    if (k === 'class') n.className = v;
    else if (k.startsWith('on')) n.addEventListener(k.slice(2), v);
    else if (k === 'html') n.innerHTML = v; // only for trusted static markup (icons)
    else n.setAttribute(k, v === true ? '' : v);
  }
  for (const c of kids.flat(Infinity)) if (c != null && c !== false) n.append(c.nodeType ? c : String(c));
  return n;
}
const rupees = p => '₹' + (Number(p) / 100).toLocaleString('en-IN', { minimumFractionDigits: Number(p) % 100 ? 2 : 0, maximumFractionDigits: 2 });
const esc = s => encodeURIComponent(s);
let toastT;
function toast(msg, bad) {
  const t = $('toast'); t.textContent = msg; t.className = 'toast show' + (bad ? ' bad' : '');
  clearTimeout(toastT); toastT = setTimeout(() => (t.className = 'toast'), 3200);
}
async function api(path, body) {
  const r = await fetch('/api/shop/' + path, { method: body ? 'POST' : 'GET', headers: { 'content-type': 'application/json' }, body: body ? JSON.stringify(body) : undefined });
  const data = await r.json().catch(() => ({}));
  if (!r.ok) { const e = new Error(Array.isArray(data.message) ? data.message.join(', ') : data.message || 'Something went wrong; please try again'); e.status = r.status; throw e; }
  return data;
}
const uuid = () => (crypto.randomUUID ? crypto.randomUUID() : 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => { const r = (Math.random() * 16) | 0; return (c === 'x' ? r : (r & 3) | 8).toString(16); }));
const main = () => $('main');
const reduceMotion = matchMedia('(prefers-reduced-motion: reduce)').matches;
let lastPath = null, pageSeq = 0;
// Swaps the page. A new address turns the page (View Transitions where the browser has them, a rise-in otherwise);
// an update of the same address (data arriving, polling) swaps quietly.
function setPage(title, ...nodes) {
  document.title = title ? `${title} · ${STORE.name}` : `${STORE.name} · Srila Prabhupada's books, delivered`;
  const path = location.hash || '#/';
  const newRoute = path !== lastPath; lastPath = path;
  const seq = ++pageSeq;
  const swap = () => {
    if (seq !== pageSeq) return; // a newer page already replaced this one
    main().replaceChildren(...nodes);
    if (newRoute) window.scrollTo({ top: 0, behavior: 'instant' });
    observeReveals();
  };
  if (!newRoute || reduceMotion) return swap();
  if (document.startViewTransition) { document.startViewTransition(swap); return; }
  main().classList.remove('enter'); swap(); void main().offsetWidth; main().classList.add('enter');
}

// ---------- motion helpers ----------
const revealIO = 'IntersectionObserver' in window ? new IntersectionObserver(es => es.forEach(e => {
  if (e.isIntersecting) { e.target.classList.add('in'); revealIO.unobserve(e.target); }
}), { rootMargin: '0px 0px -8% 0px', threshold: 0.08 }) : null;
function observeReveals(root = document) {
  root.querySelectorAll('.reveal:not(.in)').forEach(el => (revealIO && !reduceMotion ? revealIO.observe(el) : el.classList.add('in')));
}
// Marks a node to rise into view when it scrolls in; i staggers siblings.
const reveal = (node, i = 0) => { node.classList.add('reveal'); node.style.setProperty('--d', `${Math.min(i, 8) * 70}ms`); return node; };
function countUp(el, to, plain) {
  const show = n => (el.textContent = plain ? String(n) : n.toLocaleString('en-IN'));
  if (reduceMotion || !revealIO) { show(to); return; }
  const io = new IntersectionObserver(([e]) => {
    if (!e.isIntersecting) return; io.disconnect();
    const t0 = performance.now(), dur = 1400;
    const from = plain ? Math.round(to * 0.95) : 0; // a year counts up from nearby, not from zero
    const step = t => { const p = Math.min(1, (t - t0) / dur); show(Math.round(from + (to - from) * (1 - Math.pow(1 - p, 3)))); if (p < 1) requestAnimationFrame(step); };
    requestAnimationFrame(step);
  });
  io.observe(el);
}
// Gentle 3D tilt that follows the pointer (desktop only).
function tilt(el, max = 8) {
  if (reduceMotion || !matchMedia('(hover: hover)').matches) return el;
  el.addEventListener('pointermove', e => {
    const r = el.getBoundingClientRect(), x = (e.clientX - r.left) / r.width - 0.5, y = (e.clientY - r.top) / r.height - 0.5;
    el.style.transform = `rotateY(${x * max * 2}deg) rotateX(${-y * max}deg)`;
  });
  el.addEventListener('pointerleave', () => { el.style.transform = ''; });
  return el;
}
function petals(n = 36) {
  if (reduceMotion) return;
  for (let i = 0; i < n; i++) {
    const p = h('i', { class: 'petal' + (i % 3 ? '' : ' g'), style: `left:${Math.random() * 100}vw;--dx:${(Math.random() - 0.5) * 240}px;--rot:${360 + Math.random() * 540}deg;animation-duration:${3 + Math.random() * 3}s;animation-delay:${Math.random() * 1.2}s` });
    document.body.append(p); setTimeout(() => p.remove(), 7500);
  }
}
const MANDALA = '<svg viewBox="0 0 200 200" fill="none" stroke="#e4c57f" stroke-width=".6"><circle cx="100" cy="100" r="96"/><circle cx="100" cy="100" r="84"/><circle cx="100" cy="100" r="30"/><circle cx="100" cy="100" r="18"/>' +
  Array.from({ length: 16 }, (_, i) => `<g transform="rotate(${i * 22.5} 100 100)"><path d="M100 70c9-14 9-34 0-52-9 18-9 38 0 52z"/><path d="M100 82c5-6 5-12 0-18-5 6-5 12 0 18z"/><circle cx="100" cy="9" r="2.2"/></g>`).join('') + '</svg>';
const mandala = cls => h('div', { class: 'mandala' + (cls ? ' ' + cls : ''), 'aria-hidden': 'true', html: MANDALA });
const ICONS = {
  ship: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"><path d="M3 7l9-4 9 4v10l-9 4-9-4z"/><path d="M3 7l9 4 9-4M12 11v10"/></svg>',
  lock: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6"><rect x="5" y="10" width="14" height="10" rx="2"/><path d="M8 10V7a4 4 0 0 1 8 0v3"/></svg>',
  book: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"><path d="M4 5c3-1.5 6-1.5 8 .5 2-2 5-2 8-.5v14c-3-1.5-6-1.5-8 .5-2-2-5-2-8-.5z"/><path d="M12 5.5v14"/></svg>',
  lotus: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"><path d="M12 4c2 2.5 3 5 3 7.5S14 16 12 17.5C10 16 9 14 9 11.5S10 6.5 12 4z"/><path d="M5 9c3 .5 5 2.5 6 5M19 9c-3 .5-5 2.5-6 5M3 14c3 3 6 4 9 4s6-1 9-4"/></svg>',
};
// Native script initials for language tiles and menus.
const SCRIPT = { English: 'Aa', Telugu: 'తె', Tamil: 'த', Hindi: 'हि', Kannada: 'ಕ', Malayalam: 'മ', Bengali: 'বা', Marathi: 'म', Gujarati: 'ગુ', Odia: 'ଓ', Oriya: 'ଓ', Punjabi: 'ਪੰ', Sanskrit: 'सं', Nepali: 'ने', Assamese: 'অ', Urdu: 'اُ', Konkani: 'को' };
const scriptFor = l => SCRIPT[l] || (l || '?').slice(0, 2);

// ---------- config ----------
let CFG = { payments: false, shipping: { flatPaise: 6000, freeAbovePaise: 99900 }, maxLineQty: 50 };
const shippingFor = sub => (sub >= CFG.shipping.freeAbovePaise ? 0 : CFG.shipping.flatPaise);

// ---------- covers ----------
// Jewel tones that sit well with navy and gold: sapphire, amethyst, garnet, emerald, bronze, indigo, teal.
const PALETTES = [['#0f1f45', '#2c4d86'], ['#3a1838', '#74386a'], ['#4d151d', '#8e3434'], ['#10362e', '#2f6b5a'], ['#33230c', '#8a6424'], ['#1c1840', '#4a3d8a'], ['#0e3340', '#2d6a7a']];
const LOTUS = '<svg viewBox="0 0 64 40"><path d="M32 2c4 5 6 10 6 15s-2 9-6 12c-4-3-6-7-6-12s2-10 6-15zM18 12c6 1 10 5 12 10 1 3 1 6 0 8-5-1-9-4-11-9-1-3-1-6-1-9zM46 12c-6 1-10 5-12 10-1 3-1 6 0 8 5-1 9-4 11-9 1-3 1-6 1-9z" fill="#f2d58a"/></svg>';
function cover(b, big) {
  if (b.cover_id) return h('div', { class: 'cover' }, h('img', { src: `/api/shop/cover/${b.cover_id}`, alt: `Cover of ${b.title}`, loading: 'lazy' }));
  let n = 0; for (const ch of b.title || '') n = (n * 31 + ch.charCodeAt(0)) >>> 0;
  const [a, c] = PALETTES[n % PALETTES.length];
  return h('div', { class: 'cover gen' + (big ? ' big' : ''), style: `background:linear-gradient(160deg,${a},${c})`, role: 'img', 'aria-label': b.title },
    h('div', { class: 'gl' }, b.language || ''), h('div', { class: 'gt' }, b.title), h('div', { class: 'gm', html: LOTUS }));
}

// ---------- cart (localStorage) ----------
const CART_KEY = 'bbtShopCart.v1';
let cart = [];
try { cart = JSON.parse(localStorage.getItem(CART_KEY) || '[]').filter(x => x && x.id && x.qty > 0); } catch { cart = []; }
const saveCart = () => { localStorage.setItem(CART_KEY, JSON.stringify(cart)); renderCartCount(); };
const cartCount = () => cart.reduce((s, x) => s + x.qty, 0);
const cartSubtotal = () => cart.reduce((s, x) => s + x.qty * x.price_paise, 0);
function renderCartCount() {
  const n = cartCount(), e = $('cartCount');
  e.textContent = n; e.hidden = !n;
}
// A copy of the cover flies from where it was tapped into the cart button.
function flyToCart(fromEl) {
  const src = fromEl && fromEl.querySelector ? (fromEl.matches('.cover') ? fromEl : fromEl.querySelector('.cover')) : null;
  if (!src || reduceMotion) return;
  const a = src.getBoundingClientRect(), b = $('cartBtn').getBoundingClientRect();
  if (!a.width) return;
  const f = src.cloneNode(true); f.classList.add('flyer');
  Object.assign(f.style, { left: a.left + 'px', top: a.top + 'px', width: a.width + 'px', height: a.height + 'px', margin: 0 });
  document.body.append(f);
  requestAnimationFrame(() => requestAnimationFrame(() => {
    const s = 26 / a.width;
    f.style.transform = `translate(${b.left + b.width / 2 - a.left - a.width / 2}px,${b.top + b.height / 2 - a.top - a.height / 2}px) scale(${s}) rotate(18deg)`;
    f.style.opacity = '.3';
  }));
  setTimeout(() => f.remove(), 850);
}
function addToCart(b, qty = 1, quiet, fromEl) {
  if (fromEl) flyToCart(fromEl);
  const max = Math.min(b.available ?? CFG.maxLineQty, CFG.maxLineQty);
  if (max <= 0) { toast('Sorry, this book is out of stock', true); return false; }
  const line = cart.find(x => x.id === b.id);
  const want = (line ? line.qty : 0) + qty;
  if (want > max) toast(`Only ${max} ${max === 1 ? 'copy' : 'copies'} available`, true);
  if (line) { line.qty = Math.min(want, max); line.price_paise = b.price_paise; line.available = max; }
  else cart.push({ id: b.id, title: b.title, language: b.language, cover_id: b.cover_id || null, price_paise: b.price_paise, available: max, qty: Math.min(qty, max) });
  saveCart();
  const btn = $('cartBtn'); setTimeout(() => { btn.classList.remove('bump'); void btn.offsetWidth; btn.classList.add('bump'); }, fromEl && !reduceMotion ? 650 : 0);
  if (!quiet) toast(`Added “${b.title}” to your cart`);
  return true;
}
function setQty(id, q) {
  const line = cart.find(x => x.id === id); if (!line) return;
  if (q <= 0) cart = cart.filter(x => x.id !== id);
  else line.qty = Math.min(q, line.available || CFG.maxLineQty);
  saveCart();
}
function qtyControl(value, onChange, max) {
  return h('div', { class: 'qty' },
    h('button', { type: 'button', 'aria-label': 'Fewer', onclick: () => onChange(value - 1) }, '−'),
    h('span', { 'aria-live': 'polite' }, value),
    h('button', { type: 'button', 'aria-label': 'More', disabled: max != null && value >= max, onclick: () => onChange(value + 1) }, '+'));
}

// ---------- drawer ----------
function openCart() {
  renderDrawer(); const d = $('drawer'); d.classList.add('open', 'opening'); setTimeout(() => d.classList.remove('opening'), 1200); $('drawer').setAttribute('aria-hidden', 'false'); $('drawerClose').focus(); document.body.style.overflow = 'hidden'; }
function closeCart() { $('drawer').classList.remove('open'); $('drawer').setAttribute('aria-hidden', 'true'); document.body.style.overflow = ''; }
function freeNudge(sub) {
  const free = CFG.shipping.freeAbovePaise;
  if (!free || sub <= 0) return null;
  if (sub >= free) return h('div', { class: 'nudge ok' }, '✓ Your order ships free');
  return h('div', { class: 'nudge' }, `Add ${rupees(free - sub)} more for free delivery`, h('div', { class: 'barw' }, h('i', { style: `width:${Math.min(100, (sub / free) * 100)}%` })));
}
function renderDrawer() {
  const body = $('drawerBody'), foot = $('drawerFoot');
  if (!cart.length) {
    body.replaceChildren(h('div', { class: 'empty' }, h('div', { class: 'big' }, '📖'), h('p', null, 'Your cart is empty.'), h('a', { class: 'btn dark', href: '#/books', onclick: closeCart }, 'Browse books')));
    foot.replaceChildren();
    return;
  }
  body.replaceChildren(...cart.map((x, i) => h('div', { class: 'line', style: `animation-delay:${Math.min(i, 8) * 60 + 120}ms` },
    h('a', { href: `#/book/${x.id}`, onclick: closeCart }, cover(x)),
    h('div', null, h('div', { class: 'lt' }, x.title), h('div', { class: 'ls' }, `${x.language} · ${rupees(x.price_paise)}`),
      h('div', { style: 'display:flex;gap:12px;align-items:center;margin-top:6px' }, qtyControl(x.qty, q => { setQty(x.id, q); renderDrawer(); }, x.available),
        h('button', { class: 'rm', type: 'button', onclick: () => { setQty(x.id, 0); renderDrawer(); } }, 'Remove'))),
    h('b', null, rupees(x.qty * x.price_paise)))));
  const sub = cartSubtotal(), ship = shippingFor(sub);
  foot.replaceChildren(freeNudge(sub) || '',
    h('div', { class: 'sum' }, h('span', null, `Subtotal (${cartCount()} items)`), h('b', null, rupees(sub))),
    h('div', { class: 'sum' }, h('span', null, 'Delivery'), h('span', null, ship ? rupees(ship) : 'Free')),
    h('div', { class: 'sum total' }, h('span', null, 'Total'), h('span', null, rupees(sub + ship))),
    h('a', { class: 'btn primary block', style: 'margin-top:12px', href: '#/checkout', onclick: closeCart }, 'Checkout securely →'));
}

// ---------- cards ----------
function stockBadge(b) {
  if (b.available <= 0) return h('span', { class: 'badge out' }, 'Out of stock');
  if (b.available <= 5) return h('span', { class: 'badge low' }, `Only ${b.available} left`);
  return null;
}
function addButton(b, pic, label = 'Add to cart') {
  const btn = h('button', { class: 'add', type: 'button', disabled: b.available <= 0, onclick: () => {
    if (!addToCart(b, 1, true, pic)) return;
    document.querySelectorAll(`.add[data-id="${b.id}"]`).forEach(x => { x.classList.add('done'); x.textContent = '✓ Added'; setTimeout(() => { x.classList.remove('done'); x.textContent = x.dataset.label; }, 1600); });
  } }, b.available > 0 ? label : 'Sold out');
  btn.dataset.id = b.id; btn.dataset.label = label;
  return btn;
}
function card(b, i = 0) {
  const pic = h('a', { class: 'pic', href: `#/book/${b.id}`, 'aria-label': b.title }, cover(b), h('span', { class: 'shine' }));
  const flag = b.available <= 0 ? stockBadge(b) : b.featured ? h('span', { class: 'badge star' }, '★') : stockBadge(b);
  return h('article', { class: 'card', style: `animation-delay:${Math.min(i, 12) * 45}ms` },
    h('div', { style: 'position:relative' }, pic,
      b.available > 0 ? h('div', { class: 'quick' }, addButton(b, pic, 'Quick add')) : null),
    h('div', { class: 'body' },
      h('div', { class: 'lang' }, h('span', null, b.language), flag),
      h('a', { class: 't', href: `#/book/${b.id}` }, b.title),
      h('div', { class: 'row' }, h('span', { class: 'price' }, rupees(b.price_paise)), addButton(b, pic, 'Add'))));
}
// A horizontal shelf of cards with arrows (swipe on phones).
function rail(items) {
  const grid = h('div', { class: 'grid' }, items.map(card));
  const nav = h('div', { class: 'railNav' },
    h('button', { type: 'button', 'aria-label': 'Scroll left', onclick: () => grid.scrollBy({ left: -grid.clientWidth * 0.8 }) }, '←'),
    h('button', { type: 'button', 'aria-label': 'Scroll right', onclick: () => grid.scrollBy({ left: grid.clientWidth * 0.8 }) }, '→'));
  return { node: h('div', { class: 'rail' }, grid), nav };
}
const sectionHead = (eyebrow, title, sub, more) => h('div', { class: 'head' },
  h('div', null, h('span', { class: 'eyebrow' }, eyebrow), h('h2', null, title), sub ? h('p', null, sub) : null), more || null);
const skeletons = n => h('div', { class: 'grid' }, Array.from({ length: n }, () => h('div', { class: 'sk' })));
function failBox(e, retry) {
  return h('div', { class: 'empty' }, h('div', { class: 'big' }, '🪔'), h('p', null, e.message), retry ? h('button', { class: 'btn dark', onclick: retry }, 'Try again') : null);
}

// ---------- pages ----------
let languagesCache = null;
const languages = async () => languagesCache || (languagesCache = await api('languages'));

// Classic BBT collections; each tile shows only if the search finds books.
const COLLECTIONS = [['Bhagavad-gītā', 'gita', 'The song of God'], ['Śrīmad-Bhāgavatam', 'bhagavatam', 'The beautiful story'], ['Caitanya-caritāmṛta', 'caitanya', 'Life of Lord Caitanya'], ['Kṛṣṇa book', 'krsna', 'Pastimes of Kṛṣṇa']];

async function homePage() {
  const featured = h('div', null, skeletons(5)), popular = h('div', null, skeletons(10)), langs = h('div', { class: 'langs' });
  const colls = h('div', { class: 'collections' }), stats = h('div', { class: 'stats' });
  const fan = h('div', { class: 'fan' });
  const stack = h('div', { class: 'heroStack', 'aria-hidden': 'true' }, fan);
  const featuredNav = h('div');
  // Hero covers lean towards the pointer.
  if (!reduceMotion) stack.addEventListener('pointermove', e => { const r = stack.getBoundingClientRect(); fan.style.transform = `rotateY(${((e.clientX - r.left) / r.width - 0.5) * 16}deg) rotateX(${-((e.clientY - r.top) / r.height - 0.5) * 10}deg)`; });
  stack.addEventListener('pointerleave', () => { fan.style.transform = ''; });

  setPage('',
    h('section', { class: 'hero' }, mandala(), mandala('two'), h('div', { class: 'glow' }),
      h('div', { class: 'wrap heroIn' },
        h('div', null,
          h('span', { class: 'eyebrow' }, 'ISKCON Tirupati · Bhaktivedanta Book Trust'),
          h('h1', null, 'Timeless wisdom, ', h('em', null, 'delivered'), ' to your door'),
          h('p', { class: 'lead' }, 'Bhagavad-gītā As It Is, Śrīmad-Bhāgavatam and all of Śrīla Prabhupāda’s books, in English, Telugu, Tamil, Hindi and many more languages.'),
          h('div', { class: 'ctas' }, h('a', { class: 'btn primary', href: '#/books' }, 'Browse all books ', h('span', { class: 'arrow' }, '→')), h('a', { class: 'btn ghost', href: '#/books?featured=1' }, 'Featured titles')),
          h('p', { class: 'verse' }, 'In this world, there is nothing so sublime and pure as transcendental knowledge.', h('small', null, 'Bhagavad-gītā 4.38'))),
        stack),
      h('div', { class: 'heroWave', 'aria-hidden': 'true', html: '<svg viewBox="0 0 1440 70" preserveAspectRatio="none" width="100%" height="100%"><path d="M0 70V36c240 30 480 34 720 16S1200 8 1440 30v40z" fill="currentColor"/></svg>' })),
    h('div', { class: 'wrap' }, reveal(h('div', { class: 'trust' },
      ...[['ship', 'Ships across India', `Dispatched within ${STORE.dispatchDays}`], ['lock', 'Secure payment', 'UPI, cards, net banking'], ['book', 'Original BBT editions', 'Straight from the source'], ['lotus', 'Serves the mission', 'Every order spreads the books']]
        .map(([i, b, s]) => h('div', null, h('i', { html: ICONS[i] }), h('div', null, h('b', null, b), h('span', null, s))))))),
    h('section', { class: 'band' }, h('div', { class: 'wrap' },
      reveal(sectionHead('Hand-picked', 'Featured books', 'Chosen by our book distributors in Tirupati.', h('div', { style: 'display:flex;gap:18px;align-items:center' }, h('a', { class: 'more', href: '#/books?featured=1' }, 'See all ', h('span', { class: 'arrow' }, '→')), featuredNav))),
      featured)),
    h('section', { class: 'band alt' }, h('div', { class: 'wrap' },
      reveal(sectionHead('Your mother tongue', 'Shop by language', 'The same eternal message, translated with care into the languages of India and the world.')), langs)),
    h('section', { class: 'band' }, h('div', { class: 'wrap' },
      reveal(sectionHead('Collections', 'The great works', 'Begin with the essentials of Vedic wisdom.')), colls)),
    h('section', { class: 'verseBand' }, mandala(),
      reveal(h('blockquote', null, 'Books are the basis. Preaching is the essence. Utility is the principle. Purity is the force.')),
      reveal(h('cite', null, 'Śrīla Prabhupāda'), 1),
      reveal(h('a', { class: 'btn primary', href: '#/books' }, 'Find your next book ', h('span', { class: 'arrow' }, '→')), 2)),
    h('section', { class: 'band' }, h('div', { class: 'wrap' },
      reveal(sectionHead('Most loved', 'Popular with readers', null, h('a', { class: 'more', href: '#/books' }, 'All books ', h('span', { class: 'arrow' }, '→')))), popular)),
    h('section', { class: 'band alt' }, h('div', { class: 'wrap mission' },
      reveal(h('div', { class: 'art', 'aria-hidden': 'true', html: MANDALA.replace('stroke="#e4c57f"', 'stroke="currentColor"') })),
      h('div', null,
        reveal(h('span', { class: 'eyebrow' }, 'Our mission')),
        reveal(h('h2', null, 'Every book carries the light of Kṛṣṇa'), 1),
        reveal(h('p', null, 'For over five decades the Bhaktivedanta Book Trust has published Śrīla Prabhupāda’s translations and commentaries. ISKCON Tirupati brings them to every home, from our book stalls at the holy hill of Tirumala to your doorstep.'), 2),
        reveal(stats, 3),
        reveal(h('a', { class: 'btn dark', href: '#/books', style: 'margin-top:28px' }, 'Explore the library ', h('span', { class: 'arrow' }, '→')), 4)))));

  const [f, p, l] = await Promise.allSettled([api('books?featured=1&inStock=1&pageSize=12'), api('books?inStock=1&pageSize=15'), languages()]);
  const pv = p.status === 'fulfilled' ? p.value.items : [];
  let fv = f.status === 'fulfilled' ? f.value.items : [];
  if (!fv.length) fv = pv.slice(0, 6);
  if (fv.length) { const r = rail(fv); featured.replaceChildren(r.node); if (fv.length > 4) featuredNav.replaceChildren(r.nav); }
  else featured.replaceChildren(f.status === 'rejected' ? failBox(f.reason, homePage) : h('p', { class: 'empty' }, 'New titles are being added. Please check back soon.'));
  popular.replaceChildren(pv.length ? h('div', { class: 'grid' }, pv.map(card)) : (p.status === 'rejected' ? failBox(p.reason) : ''));
  fan.replaceChildren(...(fv.length >= 3 ? fv : pv).slice(0, 3).map(b => cover(b, true)));
  if (l.status === 'fulfilled') {
    langs.replaceChildren(...l.value.map((x, i) => {
      const t = reveal(h('a', { class: 'langTile', href: `#/books?lang=${esc(x.language)}` }, h('span', { class: 'script', lang: '' }, scriptFor(x.language)), h('div', null, h('b', null, x.language), h('small', null, `${x.titles} ${x.titles === 1 ? 'title' : 'titles'}`))), i);
      t.addEventListener('pointermove', e => { const r = t.getBoundingClientRect(); t.style.setProperty('--mx', `${e.clientX - r.left}px`); t.style.setProperty('--my', `${e.clientY - r.top}px`); });
      return t;
    }));
    const titles = l.value.reduce((s, x) => s + Number(x.titles || 0), 0);
    const st = (n, label, plain) => { const b = h('b', null, '0'); countUp(b, n, plain); return h('div', null, b, h('span', null, label)); };
    stats.replaceChildren(st(titles, 'titles'), st(l.value.length, 'languages'), st(1972, 'BBT founded', true));
  }
  observeReveals(main());
  // Collections: one quick count each; tiles without books stay hidden.
  const found = await Promise.allSettled(COLLECTIONS.map(([, q]) => api(`books?q=${esc(q)}&pageSize=1`)));
  colls.replaceChildren(...COLLECTIONS.map(([title, q, sub], i) => {
    const r = found[i]; if (r.status !== 'fulfilled' || !r.value.total) return null;
    const b = r.value.items[0];
    return reveal(h('a', { class: 'coll', href: `#/books?q=${esc(q)}` }, h('div', { class: 'bg', style: `background:linear-gradient(160deg,${['#13244a', '#3a2350', '#5a2a1f', '#173f36'][i]},#0a1430)` }, cover(b)),
      h('h3', null, title), h('span', null, `${sub} · ${r.value.total} ${r.value.total === 1 ? 'book' : 'books'}`)), i);
  }).filter(Boolean));
  if (!colls.children.length) colls.closest('section').remove();
  observeReveals(main());
}

async function booksPage(params) {
  const q = params.get('q') || '', lang = params.get('lang') || '', sort = params.get('sort') || '', page = Number(params.get('page') || 1);
  const stock = params.get('stock') === '1', featured = params.get('featured') === '1';
  $('searchBox').value = q;
  const go = changes => { const p = new URLSearchParams(params); for (const [k, v] of Object.entries(changes)) v ? p.set(k, v) : p.delete(k); if (!('page' in changes)) p.delete('page'); location.hash = '#/books' + (p.toString() ? '?' + p : ''); };
  const results = h('div', null, skeletons(12)), langBox = h('div'), count = h('span', { class: 'count' }, 'Loading…');
  const title = q ? `Results for “${q}”` : featured ? 'Featured books' : lang ? `${lang} books` : 'All books';
  const eyebrow = q ? 'Search' : 'The library';
  setPage(title,
    h('section', { class: 'pageHead' }, mandala(), h('div', { class: 'wrap' },
      h('span', { class: 'eyebrow' }, eyebrow), h('h1', null, title),
      h('p', null, q ? 'Books matching your search' : 'Śrīla Prabhupāda’s books, shipped from Tirupati across India'))),
    h('div', { class: 'wrap catalog' },
    h('aside', { class: 'filters' },
      h('h3', null, 'Language'), langBox,
      h('div', { class: 'togs' },
        h('label', { class: 'tog' }, h('input', { type: 'checkbox', checked: stock, onchange: e => go({ stock: e.target.checked ? '1' : '' }) }), 'In stock only'),
        h('label', { class: 'tog' }, h('input', { type: 'checkbox', checked: featured, onchange: e => go({ featured: e.target.checked ? '1' : '' }) }), 'Featured only'))),
    h('div', null,
      h('div', { class: 'tools' }, count,
        h('select', { 'aria-label': 'Sort', onchange: e => go({ sort: e.target.value }) },
          [['', 'Most popular'], ['title', 'Title A–Z'], ['price_asc', 'Price: low to high'], ['price_desc', 'Price: high to low']].map(([v, t]) => h('option', { value: v, selected: v === sort }, t)))),
      results)));
  languages().then(ls => langBox.replaceChildren(
    h('div', { class: 'opt' + (lang ? '' : ' on'), onclick: () => go({ lang: '' }) }, 'All languages'),
    ...ls.map(x => h('div', { class: 'opt' + (x.language === lang ? ' on' : ''), onclick: () => go({ lang: x.language }) }, x.language, h('small', null, x.titles))))).catch(() => {});
  try {
    const qs = new URLSearchParams({ pageSize: '24', page: String(page) });
    if (q) qs.set('q', q); if (lang) qs.set('language', lang); if (sort) qs.set('sort', sort); if (stock) qs.set('inStock', '1'); if (featured) qs.set('featured', '1');
    const r = await api('books?' + qs);
    count.textContent = `${r.total} ${r.total === 1 ? 'book' : 'books'}`;
    if (!r.items.length) { results.replaceChildren(h('div', { class: 'empty' }, h('div', { class: 'big' }, '🔍'), h('p', null, 'No books match. Try another word or language.'), h('a', { class: 'btn dark', href: '#/books' }, 'Show all books'))); return; }
    const pages = Math.ceil(r.total / r.pageSize);
    const pager = pages > 1 ? h('div', { class: 'pager' },
      page > 1 ? h('button', { onclick: () => go({ page: String(page - 1) }) }, '‹') : null,
      ...Array.from({ length: pages }, (_, i) => i + 1).filter(n => n === 1 || n === pages || Math.abs(n - page) <= 2)
        .map((n, i, arr) => [i && n - arr[i - 1] > 1 ? h('span', { style: 'align-self:center' }, '…') : null, h('button', { class: n === page ? 'on' : null, onclick: () => go({ page: String(n) }) }, n)]),
      page < pages ? h('button', { onclick: () => go({ page: String(page + 1) }) }, '›') : null) : null;
    results.replaceChildren(h('div', { class: 'grid' }, r.items.map(card)), pager || '');
  } catch (e) { results.replaceChildren(failBox(e, () => booksPage(params))); }
}

async function bookPage(id) {
  setPage('Book', h('div', { class: 'wrap' }, h('div', { class: 'book' }, h('div', { class: 'sk', style: 'height:480px' }), h('div', null, h('div', { class: 'sk', style: 'height:200px' })))));
  let b;
  try { b = await api('books/' + esc(id)); } catch (e) { setPage('Not found', h('div', { class: 'wrap' }, failBox(e))); return; }
  let qty = 1;
  const max = Math.min(b.available, CFG.maxLineQty);
  const qtyBox = h('span');
  const drawQty = () => qtyBox.replaceChildren(qtyControl(qty, n => { qty = Math.max(1, Math.min(n, max)); drawQty(); }, max));
  drawQty();
  const art = cover(b, true);
  const artBox = h('div', { class: 'bookArt' }, tilt(art, 7));
  const buyNow = () => { if (addToCart(b, qty, true)) location.hash = '#/checkout'; };
  const buyBox = b.available > 0 ? h('div', { class: 'buy' }, qtyBox,
    h('button', { class: 'btn dark', onclick: () => addToCart(b, qty, false, art) }, 'Add to cart'),
    h('button', { class: 'btn primary', onclick: buyNow }, 'Buy now ', h('span', { class: 'arrow' }, '→'))) : null;
  const sticky = b.available > 0 ? h('div', { class: 'stickyBuy' }, h('div', { class: 'bigPrice' }, rupees(b.price_paise)),
    h('button', { class: 'btn dark', onclick: () => addToCart(b, 1, false, art) }, 'Add'), h('button', { class: 'btn primary', onclick: buyNow }, 'Buy now')) : null;
  const more = h('div');
  const stockLine = b.available > 0
    ? (b.available <= 5 ? h('div', { class: 'stock', style: 'color:var(--warn)' }, `Only ${b.available} left`) : h('div', { class: 'stock', style: 'color:var(--ok)' }, 'In stock · ships from Tirupati'))
    : h('div', { class: 'stock', style: 'color:var(--bad)' }, 'Currently out of stock');
  setPage(b.title, h('div', { class: 'wrap' },
    h('nav', { class: 'crumbs' }, h('a', { href: '#/' }, 'Home'), ' / ', h('a', { href: '#/books' }, 'Books'), ' / ', h('a', { href: `#/books?lang=${esc(b.language)}` }, b.language)),
    h('div', { class: 'book' }, artBox,
      h('div', null,
        h('span', { class: 'eyebrow' }, b.language, b.featured ? ' · Featured' : ''),
        h('h1', null, b.title),
        h('div', { class: 'meta' }, h('span', null, 'By A.C. Bhaktivedanta Swami Prabhupāda'), b.edition ? h('span', null, 'Edition ', b.edition) : null, b.isbn ? h('span', null, 'ISBN ', b.isbn) : null),
        h('div', { class: 'bigPrice' }, rupees(b.price_paise)),
        h('div', { style: 'color:var(--muted);font-size:.88rem;margin-bottom:8px' }, 'Inclusive of all taxes. ', shippingFor(b.price_paise) ? `Free delivery above ${rupees(CFG.shipping.freeAbovePaise)}.` : 'Free delivery.'),
        stockLine,
        buyBox,
        b.otherLanguages?.length ? h('div', { class: 'also' }, h('span', { class: 'eyebrow' }, 'Also available in'), h('div', { class: 'chips' }, b.otherLanguages.map(o => h('a', { class: 'chip', href: `#/book/${o.id}` }, o.language, h('small', null, rupees(o.price_paise)))))) : null,
        h('div', { class: 'perks' },
          h('div', null, h('b', null, 'Dispatch'), `Within ${STORE.dispatchDays}`),
          h('div', null, h('b', null, 'Delivery'), STORE.deliveryDays),
          h('div', null, h('b', null, 'Payment'), 'UPI · cards · net banking')),
        b.description ? [h('span', { class: 'eyebrow', style: 'margin-top:10px' }, 'About this book'), h('div', { class: 'desc' }, b.description)] : null)),
    more), sticky || '');
  // Mobile: the buy bar slides up once the main buttons scroll away.
  if (sticky && buyBox && 'IntersectionObserver' in window) {
    const io = new IntersectionObserver(([e]) => { if (!document.body.contains(sticky)) { io.disconnect(); return; } sticky.classList.toggle('show', !e.isIntersecting && e.boundingClientRect.top < 0); });
    io.observe(buyBox);
  }
  // More in the same language.
  api(`books?language=${esc(b.language)}&inStock=1&pageSize=12`).then(r => {
    const items = r.items.filter(x => x.id !== b.id).slice(0, 10);
    if (!items.length || !document.body.contains(more)) return;
    const rl = rail(items);
    more.replaceChildren(h('section', { class: 'band tight' }, reveal(sectionHead('Keep reading', `More in ${b.language}`, null, rl.nav)), rl.node));
    observeReveals(more);
  }).catch(() => {});
}

// ---------- checkout ----------
const STATES = ['Andhra Pradesh', 'Telangana', 'Tamil Nadu', 'Karnataka', 'Kerala', 'Maharashtra', 'Andaman and Nicobar Islands', 'Arunachal Pradesh', 'Assam', 'Bihar', 'Chandigarh', 'Chhattisgarh', 'Dadra and Nagar Haveli and Daman and Diu', 'Delhi', 'Goa', 'Gujarat', 'Haryana', 'Himachal Pradesh', 'Jammu and Kashmir', 'Jharkhand', 'Ladakh', 'Lakshadweep', 'Madhya Pradesh', 'Manipur', 'Meghalaya', 'Mizoram', 'Nagaland', 'Odisha', 'Puducherry', 'Punjab', 'Rajasthan', 'Sikkim', 'Tripura', 'Uttar Pradesh', 'Uttarakhand', 'West Bengal'];
const ADDR_KEY = 'bbtShopAddress.v1';
const PENDING_KEY = 'bbtShopPending.v1';

function field(name, label, input, full) {
  input.name = name; input.id = 'f_' + name;
  return h('div', { class: 'field' + (full ? ' full' : '') }, h('label', { for: input.id }, label), input, h('div', { class: 'err' }));
}
let razorpayLoading;
function loadRazorpay() {
  if (window.Razorpay) return Promise.resolve();
  return razorpayLoading || (razorpayLoading = new Promise((res, rej) => {
    const s = h('script', { src: 'https://checkout.razorpay.com/v1/checkout.js' });
    s.onload = res; s.onerror = () => { razorpayLoading = null; rej(new Error('Could not load the payment window. Check your internet and try again.')); };
    document.head.append(s);
  }));
}

async function checkoutPage() {
  if (!cart.length) { setPage('Checkout', h('div', { class: 'wrap' }, h('div', { class: 'empty' }, h('div', { class: 'big' }, '🛒'), h('p', null, 'Your cart is empty.'), h('a', { class: 'btn dark', href: '#/books' }, 'Browse books')))); return; }
  // Refresh prices and stock before showing totals.
  const fresh = await Promise.allSettled(cart.map(x => api('books/' + esc(x.id))));
  const notes = [];
  fresh.forEach((r, i) => {
    const line = cart[i];
    if (r.status === 'rejected') { notes.push(`“${line.title}” is no longer available and was removed.`); line.qty = 0; return; }
    const b = r.value;
    if (b.price_paise !== line.price_paise) notes.push(`Price of “${b.title}” is now ${rupees(b.price_paise)}.`);
    line.price_paise = b.price_paise; line.available = Math.min(b.available, CFG.maxLineQty);
    if (line.available <= 0) { notes.push(`“${b.title}” just went out of stock and was removed.`); line.qty = 0; }
    else if (line.qty > line.available) { notes.push(`Only ${line.available} of “${b.title}” available; quantity updated.`); line.qty = line.available; }
  });
  cart = cart.filter(x => x.qty > 0); saveCart();
  if (!cart.length) { checkoutPage(); return; }

  let saved = {}; try { saved = JSON.parse(localStorage.getItem(ADDR_KEY) || '{}'); } catch {}
  const inp = (type, attrs = {}) => h('input', { type, ...attrs });
  const form = h('form', { novalidate: true },
    h('div', { class: 'panel' }, h('h2', null, h('span', { class: 'n' }, '1'), 'Contact'),
      h('div', { class: 'fields' },
        field('name', 'Full name', inp('text', { autocomplete: 'name', required: true, maxlength: 80, value: saved.name || '' }), true),
        field('phone', 'Mobile number', inp('tel', { autocomplete: 'tel', inputmode: 'numeric', required: true, placeholder: '10-digit mobile', value: saved.phone || '' })),
        field('email', 'Email (for receipt, optional)', inp('email', { autocomplete: 'email', value: saved.email || '' })))),
    h('div', { class: 'panel' }, h('h2', null, h('span', { class: 'n' }, '2'), 'Delivery address'),
      h('div', { class: 'fields' },
        field('line1', 'House / flat, street', inp('text', { autocomplete: 'address-line1', required: true, maxlength: 160, value: saved.line1 || '' }), true),
        field('line2', 'Area, landmark (optional)', inp('text', { autocomplete: 'address-line2', maxlength: 160, value: saved.line2 || '' }), true),
        field('city', 'City / town', inp('text', { autocomplete: 'address-level2', required: true, maxlength: 60, value: saved.city || '' })),
        field('pincode', 'PIN code', inp('text', { autocomplete: 'postal-code', inputmode: 'numeric', required: true, maxlength: 6, value: saved.pincode || '' })),
        field('state', 'State', h('select', { autocomplete: 'address-level1', required: true }, h('option', { value: '' }, 'Choose state'), STATES.map(s => h('option', { value: s, selected: s === (saved.state || '') }, s))), true),
        field('note', 'Note for us (optional)', h('textarea', { rows: 2, maxlength: 300 }), true))));

  const payBtn = h('button', { class: 'btn primary block', type: 'button' });
  const summary = h('div', { class: 'panel summary' });
  const drawSummary = () => {
    const sub = cartSubtotal(), ship = shippingFor(sub);
    payBtn.replaceChildren(`Pay ${rupees(sub + ship)} securely`);
    summary.replaceChildren(h('h2', null, 'Order summary'),
      ...cart.map(x => h('div', { class: 'line' }, cover(x), h('div', null, h('div', { class: 'lt' }, x.title), h('div', { class: 'ls' }, `${x.language} · ${rupees(x.price_paise)}`),
        h('div', { style: 'margin-top:6px' }, qtyControl(x.qty, q => { setQty(x.id, q); if (!cart.length) { checkoutPage(); return; } drawSummary(); }, x.available))), h('b', null, rupees(x.qty * x.price_paise)))),
      h('div', { style: 'margin-top:12px' }, freeNudge(sub) || ''),
      h('div', { class: 'sum' }, h('span', null, 'Subtotal'), h('span', null, rupees(sub))),
      h('div', { class: 'sum' }, h('span', null, 'Delivery'), h('span', null, ship ? rupees(ship) : 'Free')),
      h('div', { class: 'sum total' }, h('span', null, 'Total'), h('span', null, rupees(sub + ship))),
      h('div', { style: 'margin-top:16px' }, payBtn),
      h('div', { class: 'secure' }, '🔒 Payments by Razorpay · UPI · Cards · Net banking'),
      CFG.payments ? '' : h('div', { class: 'notice bad' }, 'Online payment is switched off right now. Please try again later or visit a BBT stall.'));
  };
  drawSummary();

  setPage('Checkout', h('div', { class: 'wrap checkout' },
    h('div', null, h('span', { class: 'eyebrow' }, 'Secure checkout'), h('h1', { style: 'font-size:2.8rem;margin-top:8px' }, 'Almost there'), notes.length ? h('div', { class: 'notice info' }, notes.map(n => h('div', null, n))) : null, form),
    summary));

  const val = n => (form.elements[n].value || '').trim();
  function check() {
    let ok = true;
    const err = (n, msg) => { const f = form.elements[n].closest('.field'); f.classList.toggle('bad', !!msg); f.querySelector('.err').textContent = msg || ''; if (msg && ok) { form.elements[n].focus(); ok = false; } };
    const phone = val('phone').replace(/\D/g, '').replace(/^(91|0)(?=\d{10}$)/, '');
    err('name', val('name').length >= 2 ? '' : 'Please enter your name');
    err('phone', /^[6-9]\d{9}$/.test(phone) ? '' : 'Enter a valid 10-digit mobile number');
    err('email', !val('email') || /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(val('email')) ? '' : 'Enter a valid email or leave it blank');
    err('line1', val('line1').length >= 4 ? '' : 'Please enter your street address');
    err('city', val('city').length >= 2 ? '' : 'Please enter your city');
    err('pincode', /^[1-9]\d{5}$/.test(val('pincode')) ? '' : 'Enter a valid 6-digit PIN code');
    err('state', val('state') ? '' : 'Please choose your state');
    return ok ? phone : null;
  }

  payBtn.onclick = async () => {
    const phone = check();
    if (!phone) return;
    const addr = { name: val('name'), phone, email: val('email'), line1: val('line1'), line2: val('line2'), city: val('city'), state: val('state'), pincode: val('pincode') };
    localStorage.setItem(ADDR_KEY, JSON.stringify(addr));
    payBtn.disabled = true; payBtn.replaceChildren(h('span', { class: 'spin' }), ' Preparing secure payment…');
    try {
      await loadRazorpay();
      // Same requestId if the customer retries this exact cart, so a double click never makes two orders.
      const sig = JSON.stringify([cart.map(x => [x.id, x.qty]), addr]);
      let pend = null; try { pend = JSON.parse(sessionStorage.getItem(PENDING_KEY) || 'null'); } catch {}
      const requestId = pend && pend.sig === sig ? pend.requestId : uuid();
      sessionStorage.setItem(PENDING_KEY, JSON.stringify({ sig, requestId }));
      const sub = cartSubtotal();
      const o = await api('orders', {
        requestId, customer: { name: addr.name, phone, email: addr.email || undefined },
        address: { line1: addr.line1, line2: addr.line2 || undefined, city: addr.city, state: addr.state, pincode: addr.pincode },
        note: val('note') || undefined, lines: cart.map(x => ({ bookId: x.id, quantity: x.qty })), expectedTotalPaise: sub + shippingFor(sub),
      });
      if (o.status !== 'pending_payment') { sessionStorage.removeItem(PENDING_KEY); location.hash = '#/order/' + o.orderId; return; }
      const rp = new window.Razorpay({
        key: o.razorpayKeyId, order_id: o.razorpayOrderId, amount: o.totalPaise, currency: 'INR',
        name: 'BBT Tirupati', description: `Order ${o.orderNo}`, image: location.origin + '/logo.svg',
        prefill: { name: addr.name, contact: '+91' + phone, email: addr.email || undefined },
        notes: { order_no: o.orderNo }, theme: { color: '#13244a' },
        handler: async resp => {
          sessionStorage.removeItem(PENDING_KEY);
          cart = []; saveCart();
          rememberOrder(o.orderId, o.orderNo);
          location.hash = '#/order/' + o.orderId;
          try { await api(`orders/${o.orderId}/verify`, { razorpayOrderId: resp.razorpay_order_id, razorpayPaymentId: resp.razorpay_payment_id, razorpaySignature: resp.razorpay_signature }); } catch {}
          if (location.hash === '#/order/' + o.orderId) route();
        },
        modal: { ondismiss: () => { payBtn.disabled = false; drawSummary(); toast('Payment not completed. Your cart is saved; you can try again.'); } },
      });
      rp.on('payment.failed', r => toast(r?.error?.description || 'Payment failed; please try another method', true));
      rp.open();
    } catch (e) {
      payBtn.disabled = false; drawSummary();
      if (e.status === 409) { toast(e.message, true); sessionStorage.removeItem(PENDING_KEY); setTimeout(checkoutPage, 1200); }
      else toast(e.message, true);
    }
  };
}

// ---------- orders ----------
const ORDERS_KEY = 'bbtShopOrders.v1';
function rememberOrder(id, no) {
  let list = []; try { list = JSON.parse(localStorage.getItem(ORDERS_KEY) || '[]'); } catch {}
  list = [{ id, no, at: Date.now() }, ...list.filter(x => x.id !== id)].slice(0, 20);
  localStorage.setItem(ORDERS_KEY, JSON.stringify(list));
}
const STEPS = [['paid', 'Confirmed'], ['packed', 'Packed'], ['shipped', 'Shipped'], ['delivered', 'Delivered']];
const fmtDate = d => (d ? new Date(d).toLocaleString('en-IN', { day: 'numeric', month: 'short', year: 'numeric', hour: 'numeric', minute: '2-digit' }) : '');
function orderView(o) {
  const idx = STEPS.findIndex(s => s[0] === o.status);
  const good = idx >= 0;
  const head = {
    pending_payment: ['wait', '⏳', 'Waiting for payment', 'If you have paid, this page will update in a few seconds.'],
    needs_review: ['wait', '🙏', 'Payment received, we are checking your order', 'Our team will contact you shortly on your mobile number.'],
    cancelled: ['bad', '✕', 'This order was cancelled', 'If you were charged, the refund goes back to your original payment method in 5–7 working days.'],
    expired: ['bad', '⌛', 'Payment was not completed', 'No money was taken. You can place the order again from your cart.'],
  }[o.status] || ['', o.status === 'delivered' ? '🙏' : '✓', o.status === 'delivered' ? 'Delivered. Hare Kṛṣṇa!' : 'Thank you! Your order is confirmed', `Order ${o.orderNo} · we will ship it within ${STORE.dispatchDays}.`];
  return h('div', null,
    h('div', { class: 'orderHead' }, h('div', { class: 'seal ' + head[0] }, head[1]), h('h1', { style: 'font-size:2.2rem' }, head[2]), h('p', { style: 'color:var(--muted)' }, head[3])),
    h('div', { class: 'narrow' },
      good ? (() => {
        const fill = h('div', { class: 'fill' });
        requestAnimationFrame(() => requestAnimationFrame(() => { fill.style.width = `${(76 * idx) / (STEPS.length - 1)}%`; }));
        return h('div', { class: 'steps' }, fill, STEPS.map(([k, label], i) => h('div', { class: 's' + (i <= idx ? ' done' : '') + (i === idx + 1 ? ' now' : '') }, h('div', { class: 'dot' }, i <= idx ? '✓' : i + 1), label)));
      })() : null,
      o.trackingNo ? h('div', { class: 'notice info' }, h('b', null, 'Shipped with ', o.courier || 'courier'), h('div', null, 'Tracking number: ', h('b', { style: 'user-select:all' }, o.trackingNo))) : null,
      h('div', { class: 'panel', style: 'margin-top:18px' },
        h('dl', { class: 'kv' }, h('dt', null, 'Order number'), h('dd', null, o.orderNo), h('dt', null, 'Placed'), h('dd', null, fmtDate(o.createdAt)),
          o.paidAt ? [h('dt', null, 'Paid'), h('dd', null, fmtDate(o.paidAt))] : null, h('dt', null, 'Deliver to'), h('dd', null, `${o.customerName}, ${o.city} ${o.pincode}`)),
        h('div', { style: 'margin-top:14px' }, o.lines.map(l => h('div', { class: 'line' }, cover({ ...l, id: l.book_id }), h('div', null, h('div', { class: 'lt' }, l.title), h('div', { class: 'ls' }, `${l.language} · ${l.quantity} × ${rupees(l.price_paise)}`)), h('b', null, rupees(l.quantity * l.price_paise))))),
        h('div', { class: 'sum' }, h('span', null, 'Subtotal'), h('span', null, rupees(o.subtotalPaise))),
        h('div', { class: 'sum' }, h('span', null, 'Delivery'), h('span', null, o.shippingPaise ? rupees(o.shippingPaise) : 'Free')),
        h('div', { class: 'sum total' }, h('span', null, 'Total'), h('span', null, rupees(o.totalPaise)))),
      h('p', { style: 'text-align:center;margin-top:24px' }, h('a', { class: 'btn dark', href: '#/books' }, 'Continue shopping'))));
}
let pollTimer;
async function orderPage(id) {
  setPage('Your order', h('div', { class: 'orderHead' }, h('span', { class: 'spin dark' }), h('p', null, 'Confirming your payment…')));
  let tries = 0;
  const load = async () => {
    try {
      const o = await api(`orders/${esc(id)}/status`);
      if (location.hash !== '#/order/' + id) return;
      setPage(`Order ${o.orderNo}`, orderView(o));
      // Celebrate once per order, the first time it shows as paid on this device.
      const k = 'bbtShopCelebrated.' + o.orderNo;
      if (o.status === 'paid' && !sessionStorage.getItem(k) && !localStorage.getItem(k)) { localStorage.setItem(k, '1'); setTimeout(() => petals(), 350); }
      if (o.status === 'pending_payment' && ++tries < 40) pollTimer = setTimeout(load, 3000);
    } catch (e) { setPage('Order', h('div', { class: 'wrap' }, failBox(e, () => orderPage(id)))); }
  };
  load();
}

function trackPage(params) {
  let mine = []; try { mine = JSON.parse(localStorage.getItem(ORDERS_KEY) || '[]'); } catch {}
  const out = h('div');
  const form = h('form', { class: 'panel', onsubmit: async e => {
    e.preventDefault();
    const no = form.elements.no.value.trim(), phone = form.elements.phone.value.trim();
    if (!no || !phone) { toast('Enter your order number and mobile', true); return; }
    out.replaceChildren(h('div', { class: 'orderHead' }, h('span', { class: 'spin dark' })));
    try { out.replaceChildren(orderView(await api(`track?orderNo=${esc(no)}&phone=${esc(phone)}`))); }
    catch (er) { out.replaceChildren(h('div', { class: 'notice bad' }, er.message)); }
  } },
    h('div', { class: 'fields' },
      field('no', 'Order number', h('input', { type: 'text', placeholder: 'e.g. BBT1001', value: params.get('no') || '', required: true })),
      field('phone', 'Mobile number used at checkout', h('input', { type: 'tel', inputmode: 'numeric', required: true }))),
    h('button', { class: 'btn primary', style: 'margin-top:8px' }, 'Track order'));
  setPage('Track your order', h('div', { class: 'narrow', style: 'padding-top:40px' },
    h('h1', { style: 'font-size:2.2rem' }, 'Track your order'), h('span', { class: 'ornament' }),
    mine.length ? h('div', { class: 'notice info' }, h('b', null, 'Orders from this device: '), mine.map((x, i) => [i ? ', ' : '', h('a', { href: '#/order/' + x.id }, x.no)])) : null,
    form, out));
}

// ---------- content pages ----------
function contentPage(name) {
  const contact = [STORE.org, STORE.address, STORE.phone && `Phone: ${STORE.phone}`, STORE.email && `Email: ${STORE.email}`, `Hours: ${STORE.hours}`].filter(Boolean);
  const pages = {
    contact: ['Contact us', [['', contact.join('\n')], ['Questions about an order?', 'Please keep your order number (it starts with BBT) ready. You can also see your order status any time on the Track order page.']]],
    shipping: ['Shipping policy', [
      ['Where we deliver', 'We ship to all serviceable PIN codes in India through India Post and trusted courier partners.'],
      ['Dispatch and delivery time', `Orders are packed at our Tirupati godown and dispatched within ${STORE.dispatchDays} of payment. Delivery usually takes ${STORE.deliveryDays} after dispatch, depending on your location.`],
      ['Delivery charges', `A flat delivery charge of ${rupees(CFG.shipping.flatPaise)} applies to orders below ${rupees(CFG.shipping.freeAbovePaise)}. Orders of ${rupees(CFG.shipping.freeAbovePaise)} or more are delivered free.`],
      ['Tracking', 'When your parcel ships, the courier name and tracking number appear on your order page.']]],
    refunds: ['Cancellation & refunds', [
      ['Cancelling an order', 'You can ask us to cancel your order any time before it is shipped. Contact us with your order number and we will cancel it and refund the full amount.'],
      ['Damaged or wrong books', 'If a book arrives damaged or is not what you ordered, contact us within 7 days of delivery with a photo. We will send a replacement or refund it.'],
      ['How refunds are paid', 'Refunds go back to the original payment method through Razorpay. Banks usually credit them within 5 to 7 working days.']]],
    terms: ['Terms of use', [
      ['', `This website is operated by ${STORE.org} to distribute books published by the Bhaktivedanta Book Trust. By placing an order you agree to these terms.`],
      ['Prices and availability', 'Prices are in Indian rupees and include applicable taxes. Stock is shared with our book stalls, so availability can change; if a book becomes unavailable after you pay, we will refund it in full.'],
      ['Payments', 'Payments are processed securely by Razorpay. We do not see or store your card or bank details.']]],
    privacy: ['Privacy policy', [
      ['What we collect', 'Your name, mobile number, optional email and delivery address, only to deliver your order and contact you about it.'],
      ['What we do not do', 'We do not sell or share your details with anyone except the courier delivering your parcel and our payment partner Razorpay.'],
      ['Your device', 'Your cart and saved address are kept in your own browser so you do not have to type them again. Clearing your browser data removes them.']]],
  };
  const p = pages[name];
  if (!p) { notFound(); return; }
  setPage(p[0], h('div', { class: 'prose' }, h('h1', null, p[0]), h('span', { class: 'ornament' }), p[1].map(([t, body]) => [t ? h('h2', null, t) : null, h('p', { style: 'white-space:pre-line' }, body)])));
}
function notFound() { setPage('Not found', h('div', { class: 'wrap' }, h('div', { class: 'empty' }, h('div', { class: 'big' }, '🪷'), h('p', null, 'This page could not be found.'), h('a', { class: 'btn dark', href: '#/' }, 'Go home')))); }

// ---------- router ----------
function route() {
  clearTimeout(pollTimer);
  const raw = location.hash.replace(/^#/, '') || '/';
  if (raw === 'main') { main().focus(); return; } // skip link
  const [path, qs] = raw.split('?');
  const params = new URLSearchParams(qs || '');
  const parts = path.split('/').filter(Boolean);
  if (!parts.length) return homePage();
  if (parts[0] !== 'books') $('searchBox').value = '';
  switch (parts[0]) {
    case 'books': return booksPage(params);
    case 'book': return parts[1] ? bookPage(parts[1]) : notFound();
    case 'checkout': return checkoutPage();
    case 'order': return parts[1] ? orderPage(parts[1]) : notFound();
    case 'track': return trackPage(params);
    case 'page': return contentPage(parts[1]);
    default: return notFound();
  }
}

// ---------- boot ----------
$('year').textContent = new Date().getFullYear();
$('cartBtn').onclick = openCart;
$('drawerClose').onclick = closeCart;
$('drawer').addEventListener('click', e => { if (e.target === $('drawer')) closeCart(); });
document.addEventListener('keydown', e => { if (e.key === 'Escape') closeCart(); });
$('searchForm').addEventListener('submit', e => { e.preventDefault(); const q = $('searchBox').value.trim(); location.hash = '#/books' + (q ? '?q=' + esc(q) : ''); });
window.addEventListener('hashchange', route);
window.addEventListener('storage', e => { if (e.key === CART_KEY) { try { cart = JSON.parse(e.newValue || '[]'); } catch { cart = []; } renderCartCount(); } });
renderCartCount();

// Announcement marquee (the list is doubled so the loop is seamless).
function drawRibbon() {
  const msgs = [`Free delivery on orders above ${rupees(CFG.shipping.freeAbovePaise)}`, 'Shipped from Tirupati across India', 'Original Bhaktivedanta Book Trust editions', 'Pay securely by UPI, cards or net banking', `Dispatched within ${STORE.dispatchDays}`];
  $('ribbonTrack').replaceChildren(...[...msgs, ...msgs].map((m, i) => h('span', { 'aria-hidden': i >= msgs.length ? 'true' : null }, m)));
}
drawRibbon();

// Header shrinks once the page scrolls; a back-to-top button appears further down.
let ticking = false;
addEventListener('scroll', () => {
  if (ticking) return; ticking = true;
  requestAnimationFrame(() => { ticking = false; const y = scrollY; $('siteHeader').classList.toggle('scrolled', y > 24); $('toTop').classList.toggle('show', y > 900); });
}, { passive: true });
$('toTop').onclick = () => scrollTo({ top: 0, behavior: reduceMotion ? 'auto' : 'smooth' });

// Mobile menu.
const nav = $('mobileNav');
const setNav = open => { nav.classList.toggle('open', open); nav.setAttribute('aria-hidden', String(!open)); $('menuBtn').setAttribute('aria-expanded', String(open)); document.body.style.overflow = open ? 'hidden' : ''; };
$('menuBtn').onclick = () => setNav(true);
nav.addEventListener('click', e => { if (e.target === nav || e.target.closest('a')) setNav(false); });
document.addEventListener('keydown', e => { if (e.key === 'Escape') setNav(false); });

// Languages menu (header dropdown + mobile menu).
const drop = $('langDrop');
drop.querySelector('button').onclick = () => { const o = !drop.classList.contains('open'); drop.classList.toggle('open', o); drop.querySelector('button').setAttribute('aria-expanded', String(o)); };
document.addEventListener('click', e => { if (!drop.contains(e.target)) drop.classList.remove('open'); });
$('langMenu').addEventListener('click', e => { if (e.target.closest('a')) drop.classList.remove('open'); });
languages().then(ls => {
  $('langMenu').replaceChildren(...ls.map(x => h('a', { href: `#/books?lang=${esc(x.language)}` }, h('i', null, scriptFor(x.language)), h('span', null, x.language, h('small', null, `${x.titles} titles`)))));
  $('mobileLangs').replaceChildren(...ls.map(x => h('a', { href: `#/books?lang=${esc(x.language)}` }, x.language, h('small', null, x.titles))));
}).catch(() => { drop.remove(); });

api('config').then(c => { CFG = { ...CFG, ...c }; drawRibbon(); }).catch(() => {}).finally(route);
