// Phase 16: public policy pages (Play Store privacy URL, Razorpay website review).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { API } from './helpers.mjs';

for (const [path, heading] of [
  ['/policies', 'Policies'], ['/privacy', 'Privacy policy'], ['/terms', 'Terms and conditions'],
  ['/refund', 'Refund and cancellation policy'], ['/shipping', 'Delivery policy'], ['/contact', 'Contact us'],
  ['/delete-account', 'Request account deletion'],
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
});
