# Phase 8 handoff: seller UI polish (Android only, v1.9.0 / versionCode 12)

No backend changes. No migrations. Don't deploy the server.

## What changed
- `ui/theme/Theme.kt`: Danger is now `#D84315` (deep orange, distinct from brand maroon). Tabular figures (`tnum`) on number styles. New `headlineSmall` and `displaySmall` styles.
- `LiveUi.kt`: new `OrnamentTitle`, `BookTile`, `IconMetricCard` and `ShiftBanner`. `PendingBanner` hides Retry when the stuck request came from a different login and explains why.
- `LiveSellTab.kt`:
  - Search results are tappable cards with a book tile, stock, price and an add icon.
  - Cart rows have tiles.
  - Animations: flash strip (auto-hides after 2.5 s), checkout bar slides in, success tick springs in.
- `LiveHomeTab.kt` (Me tab): shift banner, a "Today" ornament title and icon metric cards.
- `LiveReportsTab.kt` (Sales tab) is rewritten:
  - Section chips: My sales · Performance · Incentives.
  - Period chips (Today, Yesterday, 7 days, This month, Custom) that load automatically.
  - Sale cards: a payment icon, amount, the lines, and a VOIDED chip. Tap a card to expand it and void (only while the shift is open).
  - Performance list in plain language, plus a daily bar chart.
  - Incentive cards marked Approved or Awaiting approval.
  - **Bug fixes:** daily rows now read `day`, and incentives read `incentive_paise` and `approved_at`. The old code read keys the server doesn't send.
- `LiveScreen.kt`: the seller tabs crossfade, and the message line stays visible under the tab content.
- `app/build.gradle.kts`: 1.9.0 (12).

## Please
1. Build with `./gradlew assembleRelease`. If `Icons.AutoMirrored.Filled.MenuBook` or `Icons.AutoMirrored.Filled.ReceiptLong` doesn't resolve, swap it for `Icons.Filled.Book` or `Icons.Filled.Receipt` and its matching import. Fix any trivial compile errors (unused or missing imports) yourself.
2. Install on the phone. Log in as a seller at the GT stall and check:
   - **Sell:** search for a title. Cards show the tile, stock and price. Tapping one adds it to the cart, the flash appears and then hides, and the checkout bar slides in. Make a cash sale: the success tick animates.
   - **Me:** the green "Active shift" banner shows (or the red reason when there is no shift). The four icon cards show today's numbers.
   - **Sales → My sales:** today's sale shows as a card. Tap it, then Void → enter a reason → Confirm. The card turns VOIDED with the amount struck through, and stock is restored. Switch to Yesterday or 7 days and the list reloads.
   - **Sales → Performance:** the numbers match the Me tab. The bar chart shows at least today's bar, with day labels.
   - **Sales → Incentives:** after an admin closes a shift, the card shows its amount (not ₹0) with "Awaiting approval". It changes to Approved once the admin approves.
   - **Pending banner:** while a request from another login is stuck, the banner shows the "different login" text with only Discard.
   - Error text and chips are deep orange, not maroon.
3. Commit on `main`: `Phase 8: seller UI polish, Sales tab rewrite, incentive/daily key fixes (1.9.0)`.
4. Report back: build result, a screenshot of each tab if possible, and anything that looked off.
