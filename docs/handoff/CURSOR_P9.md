# Phase 9 handoff: royal theme + in-app camera scanner (Android only, v2.0.0 / versionCode 13)

No backend changes and no migrations. Don't deploy the server.

## What changed
- **Theme** (`ui/theme/Theme.kt`):
  - Navy `#13294B`, saffron `#F08A24`/`#E0661A`, antique gold `#D9A441` on cream `#FBF4E8`.
  - Danger is now crimson `#C62828`, so it doesn't look like a saffron button.
  - Material's lavender container tones are replaced with warm parchment, which also restyles cards, bars and dialogs on the admin and godown screens.
  - The light palette is always used.
- **New `RoyalUi.kt`:**
  - a lotus emblem drawn in code
  - `RoyalHeader` (BBT lock-up with "Book Distribution POS")
  - `NavCard`, `StatTile`, `RoyalChip`, `SaffronButton`
  - `RoyalNavBar`: Home · Sell · raised **Scan** · Stock · Performance, with a cart badge
- **`LiveUi.kt`:** `BrandBar` is a navy gradient with the lotus and a gold rule (every shell gets it). `BookTile` now looks like a cloth-bound cover with a gold frame.
- **New `ScanScreen.kt`:**
  - full-screen CameraX preview with ML Kit barcode detection
  - gold corner brackets, a moving saffron scan line and a torch button
  - scans continuously; the same code is ignored for 2.5 s
  - shows a "Book added" card and a "Done • n books • ₹x" button
- **`build.gradle.kts`:**
  - adds `camera-camera2`, `camera-lifecycle` and `camera-view` 1.4.1
  - adds `play-services-mlkit-barcode-scanning` 18.3.1
  - version is now 2.0.0 (13)
- **Manifest:** adds the `CAMERA` permission, with camera hardware marked not required.
- **Seller shell** (`LiveScreen.kt`):
  - Home is the first tab, with the royal header.
  - Other tabs use a navy bar ("Sell Books", "Stall Stock", "Performance").
  - The Scan button opens the scanner. Scanned codes go into `LiveSellBridge.scanQueue`, and the Sell tab adds them through the same logic as hardware scans.
- **Login:** navy gradient, logo, gold rules, a cream card and a saffron Login button.
- **Home** (`LiveHomeTab.kt`, `MeTab` renamed to `HomeTab`):
  - stall card with a green "● Shift Active" pill
  - Today's Sales and Books Sold tiles, plus My sales and Incentive
  - Sell / Stock / Performance cards
  - account card with Logout
- **Sell** (`LiveSellTab.kt`):
  - rounded search field with a barcode button that opens the new scanner
  - language chips (All plus the stall's languages)
  - each book is a cover row with price, stock and **− qty +** steppers (the 60 most relevant shown)
  - bottom "Current Sale" panel: fold-out lines, Total Payable, a UPI | Cash switch and a "Complete Sale (₹…)" button that opens the existing cash or UPI flow
  - Mixed payment is not included (it needs a backend change later)
- `ScanInput` (also used by onboarding) has the new rounded style. Onboarding still uses the Google scanner.

## Please
1. Run `./gradlew assembleRelease`. Fix trivial compile errors yourself, such as imports, a deprecated `LocalLifecycleOwner`, or `Path.quadraticTo` vs `quadraticBezierTo`, and list them in your report.
2. Install on the phone. On first scan, allow the camera when Android asks.
3. Seller checks:
   - **Login:** the royal login screen appears.
   - **Home:** navy header with the gold lotus and "Book Distribution POS". The stall card shows "Shift Active". The tiles show today's figures. The cards open Sell, Stock and Performance. Logout works.
   - **Scan button:** the camera opens with brackets and a moving line. Scan a linked barcode, e.g. a test book linked from the godown: the beep sounds, the "Book added" card shows the title, price and stock, and the cart badge goes up. Holding the same book steady doesn't add it again for 2.5 s. An unknown code shows "Unknown barcode …". The torch toggles. Back or Done returns to Sell.
   - **Sell:** language chips filter the list. + and − change the quantity, the row gets a saffron border when it's in the cart, and + stops at the stock limit. Current Sale opens and closes, its lines and Clear sale work, and Total Payable is correct.
     - Cash → Complete Sale opens the cash screen, and recording a sale shows the success dialog.
     - UPI → Complete Sale opens the Razorpay QR. Do one real test-mode UPI payment and check the sale appears automatically.
   - **Hardware scanner and typed search:** these still work in the search field.
   - **Performance tab:** loads as before. **Stock tab:** looks right.
4. Admin and godown: log in and confirm nothing looks broken (navy bar, parchment cards, no lavender anywhere).
5. Commit on `main`: `Phase 9: royal theme, in-app camera scanner, Sell steppers (2.0.0)`.
6. Report the build result, screenshots of Login, Home, Sell (with a cart), Scan and an admin screen, and anything that looked off.
