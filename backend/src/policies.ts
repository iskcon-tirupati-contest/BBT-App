// Public policy pages (Play Store privacy URL, Razorpay website review): privacy, terms, refund, shipping, contact.
// Organisation details come from env so they can be corrected without a code change:
//   POLICY_ORG, POLICY_ADDRESS, POLICY_EMAIL, POLICY_PHONE, POLICY_UPDATED (YYYY-MM-DD)
import { Controller, Get, Header, Redirect } from '@nestjs/common';
import { shippingRules } from './shop';

const STORE = '/'; // these pages are opened on the website, under the store's own address
const SITE = 'https://brihatmridangavidyalaya.com/';
const DISPATCH = '2 working days', DELIVERY = '4 to 8 working days'; // the same words as STORE in shop/shop.js
const rs = (paise: number) => '₹' + (paise / 100).toLocaleString('en-IN');
const deliveryCharge = () => { const r = shippingRules(); return `${rs(r.flatPaise)} for orders below ${rs(r.freeAbovePaise)}; free from ${rs(r.freeAbovePaise)}.`; };

const esc = (s: string) => s.replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c] as string));

function org() {
  return {
    name: esc(process.env.POLICY_ORG || 'ISKCON Tirupati'),
    address: esc(process.env.POLICY_ADDRESS || 'Tirupati, Andhra Pradesh, India'),
    email: esc(process.env.POLICY_EMAIL || ''),
    phone: esc(process.env.POLICY_PHONE || ''),
    updated: esc(process.env.POLICY_UPDATED || '2026-12-27'),
  };
}

function contactLines(): string {
  const o = org();
  return `<p><strong>${o.name}</strong><br>${o.address}` +
    (o.email ? `<br>Email: <a href="mailto:${o.email}">${o.email}</a>` : '') +
    (o.phone ? `<br>Phone: <a href="tel:${o.phone}">${o.phone}</a>` : '') +
    (!o.email && !o.phone ? '<br>Please contact the temple office or the book stall manager.' : '') + '</p>';
}

const NAV = [['policies', 'All policies'], ['about', 'About us'], ['pricing', 'Pricing'], ['privacy', 'Privacy'], ['terms', 'Terms'], ['refund', 'Refunds & cancellation'], ['shipping', 'Delivery'], ['contact', 'Contact'], ['delete-account', 'Delete account']];

function page(slug: string, title: string, body: string): string {
  const o = org();
  const nav = NAV.map(([s, l]) => s === slug ? `<strong>${l}</strong>` : `<a href="/${s}">${l}</a>`).join(' · ');
  return `<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${title} | BBT Book Distribution, ${o.name}</title>
<style>
body{margin:0;font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif;background:#FBF4E8;color:#1A2238;line-height:1.6}
header{background:linear-gradient(135deg,#0A1A33,#13294B,#1F3B68);color:#fff;padding:28px 20px 22px;border-bottom:3px solid #D9A441}
header h1{margin:0;font-family:Georgia,serif;font-size:26px}header p{margin:4px 0 0;color:#F3DDA8;font-size:14px;letter-spacing:1px}
main{max-width:760px;margin:0 auto;padding:20px}nav{font-size:14px;margin-bottom:18px}a{color:#E0661A}
h2{font-family:Georgia,serif;color:#13294B;border-left:4px solid #F08A24;padding-left:10px}h3{color:#13294B;margin-bottom:4px}
.card{background:#fff;border:1px solid #F3DDA8;border-radius:14px;padding:4px 20px 14px}footer{text-align:center;color:#5B4A35;font-size:13px;padding:24px}
</style></head><body><header><h1>BBT Book Distribution</h1><p>${o.name.toUpperCase()}</p></header>
<main><nav><a href="${STORE}">← Book store</a> · ${nav}</nav><div class="card"><h2>${title}</h2><p><em>Last updated: ${o.updated}</em></p>${body}</div></main>
<footer>&copy; ${new Date().getFullYear()} ${o.name}. Books of the Bhaktivedanta Book Trust.</footer></body></html>`;
}

@Controller()
export class PoliciesApi {
  /** The api. address has no page of its own: send people to the website. */
  @Get() @Redirect(SITE, 302)
  root() {}

  @Get('policies') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  index() {
    const o = org();
    return page('policies', 'Policies', `
<p>${o.name} distributes the books of the Bhaktivedanta Book Trust (BBT) at book stalls in and around Tirupati and through the <a href="${STORE}">online book store</a>.
Sales at the stalls are recorded with the <strong>BBT Tirupati</strong> point-of-sale app used by our staff.</p>
<ul><li><a href="/about">About us</a></li><li><a href="/pricing">Pricing details</a></li><li><a href="/privacy">Privacy policy</a></li><li><a href="/terms">Terms and conditions</a></li>
<li><a href="/refund">Refund and cancellation policy</a></li><li><a href="/shipping">Delivery policy</a></li><li><a href="/contact">Contact us</a></li></ul>`);
  }

  @Get('privacy') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  privacy() {
    const o = org();
    return page('privacy', 'Privacy policy', `
<p>This policy explains what information the BBT Tirupati app, our online book store and their server collect, why, and how it is protected. The app is used only by
authorised staff of ${o.name} to record book sales at our stalls. It is not offered to the general public.</p>
<h3>Information about staff</h3>
<p>For each staff account we store a name, username, employee code, role, the stalls the person works at, and a securely hashed password.
We record which staff member made each sale, stock movement and shift action, so that stock and money can be reconciled and incentives calculated.</p>
<p>For employment records we also keep the details a staff member or the administrator enters in the staff profile: mobile numbers, address, date of birth,
blood group, family details, education, previous work and references, and the documents uploaded there, such as a photo, identity proof (Aadhaar), bank
passbook, resume and certificates. These documents are used only to verify the staff member and to pay salaries. They are stored privately on our server and
can be opened only by the staff member and the administrator. Staff can see and correct their details in the app under My profile; after the administrator
has verified them, identity details and documents can be changed only when the administrator unlocks them.</p>
<p>People who wish to join can send the same details and documents through our staff registration page. We confirm the mobile number with a one-time code and use the
details only to decide on the registration. If it is approved they become the staff profile, and we tell the person by WhatsApp. If it is declined, the details
and documents are deleted at once; the mobile number, name and decision are kept for 90 days. A form that is not finished is deleted after two days.</p>
<p>If login by mobile number is used, we send a one-time code to the staff member's mobile by WhatsApp, through our messaging provider Exotel. The app never reads
messages: WhatsApp hands over only this code, by itself or when the person taps Autofill or Copy code, or the person types it.</p>
<h3>Information about online store customers</h3>
<p>For an online order we collect the name, mobile number, delivery address and, if given, the email address. We use them only to deliver the order and to contact
the customer about it, and share them only with the courier and our payment partner Razorpay. Card and bank details are entered with Razorpay; we never see or store them.
The cart and the last address are also kept in the customer's own browser, and are removed by clearing the browser data.</p>
<h3>Information about customers at our stalls</h3>
<p>At the stalls we do <strong>not</strong> collect customers' addresses or card details. If a customer wishes, the staff member may write the customer's name and
mobile number on the bill, only to send the receipt and answer questions about the purchase. A sale record contains the books, quantities, prices, any
free items and donation, the payment method (cash or UPI), the stall and the time. For UPI payments made with a QR code generated through our payment partner
Razorpay, we keep the payment reference and amount returned by Razorpay so the payment can be matched to the sale. UPI payments are processed by
Razorpay and the customer's bank under their own privacy policies; we never see the customer's UPI PIN or bank account details.</p>
<h3>Camera</h3>
<p>The camera is used to scan book barcodes (read on the phone, never stored or sent), to photograph a document the staff member chooses to upload and, for staff, to take one photo when opening and one when closing a shift. Those shift photos carry the date, time, stall and GPS position, are stored on our server and are visible only to the temple administration, auditors and the stall manager, to confirm attendance at the stall.</p>
<h3>Location</h3>
<p>Staff phones share their GPS position only at the moment of opening or closing a shift, to confirm they are at the stall. The app does not track location in the background or at any other time.</p>
<h3>Notifications</h3>
<p>If a staff member allows notifications, the app sends short work messages to their phone, such as a new shift, a reminder, books sent to the stall or a request
waiting for approval. They are delivered through Google's Firebase Cloud Messaging. For this we store an identifier of the app on that phone, linked to the login;
it is removed when the person logs out. A message can contain the names of stalls and staff members, but no customer data, password or document. Notifications can be
turned off at any time in the phone settings. The same messages stay in the app for 60 days.</p>
<h3>Crash reports</h3>
<p>If the app crashes or hits an unexpected error, it sends a technical report (the error, the screen, app version, phone model and Android version, and the signed-in staff account) so we can fix the problem. It contains no customer data.</p>
<h3>Receipts</h3>
<p>A staff member can share a sale receipt with a customer through the phone's share menu (for example WhatsApp). The receipt contains only the
sale details listed above and the customer's name if it was given. It is sent only when the staff member chooses to share it, to the recipient they choose.</p>
<h3>Offline use</h3>
<p>When there is no network, sales are kept temporarily on the staff phone and sent to the server automatically when the connection returns.</p>
<h3>How we use and share information</h3>
<p>Information is used only to run book distribution: recording sales, managing stock, closing shifts, preventing fraud, and staff incentives.
We do not sell information or use it for advertising. We share it only with service providers who help us run the service (cloud hosting,
Razorpay for payments, couriers for online orders, Exotel and WhatsApp for login codes and registration messages, and Google Firebase for notifications), or when required by law.</p>
<h3>Security and retention</h3>
<p>All traffic between the app and the server is encrypted (HTTPS). Access is limited by role, sessions expire automatically, and the database is
backed up daily. Sales and stock records are kept as long as required for accounting and legal purposes. Staff accounts are deactivated when
someone leaves; their past sales records are kept for accounting.</p>
<h3>Your choices</h3>
<p>Staff can see and correct their details in the app, and may ask the administrator to delete uploaded documents or to deactivate their account. Customers with any question about a
payment or a receipt can contact us using the details below.</p>
<h3>Changes</h3><p>We may update this policy; the date above shows the latest version.</p>
<h3>Contact</h3>${contactLines()}`);
  }

  @Get('terms') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  terms() {
    const o = org();
    return page('terms', 'Terms and conditions', `
<p>These terms apply to purchases of books at book stalls and in the online book store operated by ${o.name}, and to use of the BBT Tirupati staff app.</p>
<h3>Purchases at our stalls</h3>
<ul><li>Prices are in Indian Rupees and are as shown at the stall and on the receipt.</li>
<li>Payment is accepted in cash or by UPI. A sale is complete when the payment is received in full; a UPI payment is complete only when it is
confirmed by the payment system, not on the basis of a screenshot.</li>
<li>Every sale has a receipt number (for example BBT-000123). Please keep it for any return.</li>
<li>Returns and refunds are covered by our <a href="/refund">refund and cancellation policy</a>.</li></ul>
<h3>Orders in the online store</h3>
<ul><li>Prices are in Indian Rupees and include applicable taxes. Any delivery charge is shown before you pay.</li>
<li>Payment is by UPI, card, net banking or wallet, processed by Razorpay. An order is confirmed when the payment is confirmed.</li>
<li>Stock is shared with our stalls. If a book is no longer available after you pay, we refund it in full.</li>
<li>Delivery is covered by our <a href="/shipping">delivery policy</a>.</li></ul>
<h3>Staff app</h3>
<ul><li>The app may be used only by staff authorised by ${o.name}, with their own username and password, which must not be shared.</li>
<li>Staff must record every sale truthfully in the app at the time of sale, and must never mark a UPI payment as received unless the app
confirms it.</li><li>We may suspend an account that is misused.</li></ul>
<h3>Liability</h3>
<p>We take care to keep the app and records accurate, but the service is provided as is. Our liability for any purchase is limited to the amount
paid for it.</p>
<h3>Governing law</h3><p>These terms are governed by the laws of India. Courts at Tirupati, Andhra Pradesh have jurisdiction.</p>
<h3>Contact</h3>${contactLines()}`);
  }

  @Get('refund') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  refund() {
    return page('refund', 'Refund and cancellation policy', `
<h3>Online orders</h3>
<ul><li>An order can be cancelled any time before it is shipped. Contact us with the order number and we refund the full amount.</li>
<li>If a book arrives damaged or is not what you ordered, contact us within <strong>7 days</strong> of delivery with a photo. We send a replacement or refund it.</li>
<li>Refunds go back to the original payment method, normally within 5 to 7 working days.</li></ul>
<h3>Cancelling a purchase at a stall</h3>
<p>If you change your mind before leaving the stall, the stall staff can cancel the sale and return your money in full, by the same method you paid.</p>
<h3>Returns at a stall</h3>
<ul><li>Books may be returned within <strong>30 days</strong> of purchase at the <strong>same stall</strong>, with the receipt number.</li>
<li>Books must be unused and in the condition they were sold in. Part of a purchase may be returned.</li>
<li>Returns are handled by the stall manager.</li>
<li>If you chose to pay the maximum price of a book, the extra amount was given as free items or as a donation. Returns are refunded at the
book's minimum price.</li></ul>
<h3>How refunds are paid</h3>
<ul><li><strong>Cash purchases</strong> are refunded in cash at the stall, immediately.</li>
<li><strong>UPI purchases</strong> are refunded in cash at the stall, or back to the original UPI account. UPI refunds normally reach the
account within 5 to 7 working days, depending on the bank.</li></ul>
<h3>Failed or duplicate UPI payments</h3>
<p>If money was debited but the sale did not complete, or you were charged twice, please contact us with the time, amount and UPI reference.
Such payments are refunded to the original account, normally within 5 to 7 working days.</p>
<h3>Contact</h3>${contactLines()}`);
  }

  @Get('shipping') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  shipping() {
    return page('shipping', 'Delivery policy', `
<h3>Online orders</h3>
<ul><li>We ship to all serviceable PIN codes in India through India Post and courier partners.</li>
<li>Orders are packed in Tirupati and dispatched within ${DISPATCH} of payment. Delivery usually takes ${DELIVERY} after dispatch, depending on the place.</li>
<li>Delivery charge: ${deliveryCharge()}</li>
<li>When the parcel is sent, the courier name and tracking number appear on the order page.</li></ul>
<h3>At our book stalls</h3>
<p>Books are handed over at the stall as soon as the payment is complete. No delivery charge applies.</p>
<h3>Contact</h3>${contactLines()}`);
  }

  @Get('about') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  about() {
    const o = org();
    return page('about', 'About us', `
<p>${o.name} distributes the books of His Divine Grace A.C. Bhaktivedanta Swami Prabhupada, published by the Bhaktivedanta Book Trust (BBT).</p>
<h3>What we sell</h3><p>Printed books and magazines, in several Indian languages and English.</p>
<h3>Where we sell</h3>
<ul><li><strong>Online:</strong> the <a href="${STORE}">BBT Tirupati Book Store</a>, delivered across India.</li>
<li><strong>Book stalls:</strong> in and around Tirupati. Our staff record each sale in the BBT Tirupati app, and customers pay in cash or by UPI.</li></ul>
<h3>Contact</h3>${contactLines()}`);
  }

  @Get('pricing') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  pricing() {
    return page('pricing', 'Pricing details', `
<ul><li>All prices are in Indian Rupees and include applicable taxes.</li>
<li>The price of each book is shown on its page in the <a href="${STORE}">online store</a>, and at the stall. There are no subscriptions or hidden charges.</li>
<li>Delivery of online orders: ${deliveryCharge()}</li>
<li>The full amount, with delivery, is shown before you pay.</li></ul>
<h3>Contact</h3>${contactLines()}`);
  }

  @Get('contact') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  contact() {
    return page('contact', 'Contact us', `
<p>For questions about a purchase, a receipt, a refund or a UPI payment, please contact:</p>${contactLines()}
<p>Please mention your order number, your receipt number (for example BBT-000123) or, for a UPI payment, the date, time, amount and UPI reference.</p>
<p>Staff who want their app account removed can use our <a href="/delete-account">account deletion</a> page.</p>`);
  }

  @Get('delete-account') @Header('Content-Type', 'text/html; charset=utf-8') @Header('Cache-Control', 'public, max-age=3600')
  deleteAccount() {
    const o = org();
    return page('delete-account', 'Request account deletion', `
<p>The <strong>BBT Tirupati</strong> app is used only by authorised staff of ${o.name}. Staff accounts are created by temple administrators; there is no public self-sign-up.</p>
<h3>How to request deletion of your staff account</h3>
<ol>
<li>Email <a href="mailto:${o.email || 'iskcon.tirupati.contest@gmail.com'}">${o.email || 'iskcon.tirupati.contest@gmail.com'}</a>
${o.phone ? ` or call <a href="tel:${o.phone.replace(/[^\d+]/g, '') || o.phone}">${o.phone}</a>` : ''}
 with the subject line <strong>BBT app account deletion</strong>.</li>
<li>Include your <strong>username</strong> and <strong>display name</strong> as shown in the app (My account), and the stalls you work at if you know them.</li>
<li>We will confirm the request and deactivate the account. Typical turnaround is <strong>7 working days</strong>.</li>
</ol>
<h3>What we delete</h3>
<ul>
<li>Login access (the account is deactivated so you can no longer sign in).</li>
<li>Session tokens and the ability to use the app.</li>
<li>Documents uploaded to the staff profile (photo, Aadhaar, bank passbook, resume, certificates).</li>
<li>Optional profile fields that are not needed for accounting (for example display name on the staff record may be anonymised).</li>
</ul>
<h3>What we keep, and for how long</h3>
<ul>
<li><strong>Sales, stock movements, shift closings and receipts</strong> that were recorded while the account was active are kept for temple accounting, audit and legal record-keeping. These rows may still reference the former staff id. They are not used for advertising.</li>
<li>Retention of financial and stock records follows temple and Indian accounting requirements (typically several years).</li>
</ul>
<h3>Partial data requests</h3>
<p>If you only need a correction (for example a wrong display name) and do not want the account closed, say so in the same email. We can update details without deleting the account.</p>
<h3>Contact</h3>${contactLines()}`);
  }
}
