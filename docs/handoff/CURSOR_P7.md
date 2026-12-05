# Cursor handoff: Phase 7 (seller UI polish + stuck-pending fix)

**Author:** Claude. Android only; there are no backend changes. Kotlin is not compiled yet.
**App version:** 1.8.0 (versionCode 11).

## What changed
- **Stuck-pending fix** (`LiveScreen.submit`): when the server answers with an HTTP error, the request is now dropped from the retry queue. That's safe: the server rolled it back and nothing was recorded. Only network failures, where the outcome is unknown, stay queued. That's what blocked the admin phone after the Razorpay "no permission" error.
- **`PendingBanner`** (new, in `LiveUi.kt`) with **Retry now / Discard** on every shell: seller, admin and godown. Before this, only the seller Profile tab could clear it.
- **Seller app layout:**
  - 4 tabs: **Sell · Stock · Sales · Me**. The app opens on Sell.
  - A maroon brand bar shows the stall, today's total and a shift status chip.
  - The Home and Profile tabs are merged into **Me** (`LiveHomeTab.kt` → `MeTab`; `LiveProfileTab.kt` is deleted).
  - A seller assigned to exactly one stall gets it selected automatically.
- **Sell screen:**
  - A fixed checkout bar (count, total, large Cash and UPI buttons).
  - Cart rows with large −/+ buttons (the bin icon removes the last copy).
  - A green or red result strip on each scan, a **beep + vibration** on scan, and a low tone + long buzz on error.
  - An empty state.
  - A success dialog with a large total and a "Give change" box.
- Admin and godown shells use the same brand bar.
- New `LiveUi.kt`: `StatusChip`, `BrandBar`, `MetricCard`, `PendingBanner`, `rememberScanFeedback`.

## Steps
1. `./gradlew clean testDebugUnitTest assembleDebug assembleRelease`. Fix only mechanical compile errors and list each fix. Backend tests aren't needed (no backend change), but run `npm test` if it's quick: expect 39/39.
2. Commit + push (Android only; no deploy needed).
3. Install 1.8.0 and check, with no production sales:
   1. **seller_gt:**
      - Opens on **Sell**, and the GT stall is selected automatically if seller_gt has only one stall.
      - The brand bar shows the stall, today's total and the shift chip.
      - Search a title → Add: a green strip appears, plus a beep and vibration.
      - The cart −/+ buttons work. At quantity 1 the − button shows a bin.
      - The checkout bar is fixed at the bottom.
      - Cash → ₹2000 → shows the change → **Back** (don't confirm).
      - The Me tab shows name/role, the shift chip, four metric cards and Logout.
   2. **Pending banner:** on the device that had the stuck outbox, the banner appears at the top with Retry/Discard.
      - If the stuck request is the old failed Razorpay start, **Retry** should answer "Server rejected it…" and clear it.
      - Otherwise use **Discard**, but only if it's that failed QR request.
   3. **bbt_admin and a godown login** (if one exists): the maroon brand bar shows with a working Logout.
   4. Logout/login still works, and the session persists after force-stop.
4. Report: build result, fixes, and screenshots of Sell (empty), Sell with cart, cash change, Me, and the pending banner.
