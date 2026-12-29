// Phase 16: public policy pages (Play Store privacy URL, Razorpay website review).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { API } from './helpers.mjs';

for (const [path, heading] of [
  ['/policies', 'Policies'], ['/privacy', 'Privacy policy'], ['/terms', 'Terms and conditions'],
  ['/refund', 'Refund and cancellation policy'], ['/shipping', 'Delivery policy'], ['/contact', 'Contact us'],
  ['/about', 'About us'], ['/pricing', 'Pricing details'], ['/delete-account', 'Request account deletion'],
]) {
  test(`policy page ${path} is public HTML`, async () => {
    const res = await fetch(API + path);
    assert.equal(res.status, 200);
    assert.match(res.headers.get('content-type') || '', /text\/html/);
    const html = await res.text();
    assert.ok(html.startsWith('<!DOCTYPE html>'));
    assert.ok(html.includes(`<h2>${heading}</h2>`), `heading on ${path}`);
    assert.ok(html.includes('ISKCON Tirupati'));
  });
}

test('privacy policy states camera and customer-data practice', async () => {
  const html = await (await fetch(API + '/privacy')).text();
  assert.match(html, /camera is used to scan book barcodes/);
  assert.match(html, /does not track location in the background/);
  assert.match(html, /do <strong>not<\/strong> collect customers/);
  assert.match(html, /For an online order we collect the name, mobile number, delivery address/);
});

test('delivery and pricing pages state the delivery charge the store really takes', async () => {
  const { shipping } = await (await fetch(API + '/shop/config')).json();
  for (const path of ['/shipping', '/pricing']) {
    const html = await (await fetch(API + path)).text();
    for (const p of [shipping.flatPaise, shipping.freeAbovePaise]) assert.ok(html.includes('₹' + (p / 100).toLocaleString('en-IN')), path);
  }
});

test('the api address itself sends people to the website', async () => {
  const r = await fetch(API + '/', { redirect: 'manual' });
  assert.equal(r.status, 302);
  assert.equal(r.headers.get('location'), 'https://brihatmridangavidyalaya.com/');
});
