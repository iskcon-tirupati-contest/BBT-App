# Phase 15 handoff: premium royal UI with motion, separate seller and admin looks (app 2.2.0 / 15)

UI only. There are no backend changes and no new dependencies (it uses Compose animation, which is already in the BOM). It has **not** been compiled; please build it.

Note: the Phase 10–14 commit 097dfb2 already took in `RoyalMotion.kt` and a few early edits. The rest is uncommitted on `main`.

## What changed
- **`RoyalMotion.kt` (motion kit):**
  - `bouncyClick`: press-shrink spring with a haptic tick
  - `staggerIn`: fade and lift entrance
  - `AnimatedRupees` / `AnimatedCount`: count-up numbers
  - `PulseDot`: live dot
  - `shimmer`, `shine`: wallet-card highlight sweep
  - `RotatingMandala`
  - `SuccessBurst`: ripple, disc pop, tick drawn with PathMeasure, confetti
  - `slideByOrder`: tab slide transition
  - `istGreeting`, `salutation`
- **`RoyalUi.kt`:**
  - `NavCard` and `SaffronButton` are bouncy; `SaffronButton` also has a shadow and shine
  - `RoyalNavBar`: animated selected pill, springy icon lift, popping cart badge, breathing halo behind Scan
  - new `QuickAction`, `QuickActionGrid` and `SectionHeader`
- **Seller (`LiveHomeTab.kt`, rewritten):**
  - "Hare Krishna, <name>" greeting
  - saffron **wallet card** (stall, pulsing "Shift Active", today's stall total counting up, Books / My sales / Incentive), with a rotating mandala and a shine sweep
  - green **cart strip** ("3 books in this sale • ₹450 Continue →") when the cart isn't empty
  - **Quick actions** grid: Sell, Scan, Stock, My sales, History, Incentive, Returns (managers only), Receipts
  - Today tiles and the account card with an initial avatar
  - staggered entrance
  - `HomeTab` has a new `onScan` parameter, wired in `LiveScreen`.
- **`LiveScreen.kt`:**
  - seller tabs slide by order (AnimatedContent instead of Crossfade)
  - the scanner slides up from the bottom
  - the start-up splash is navy with a rotating mandala and the lotus
  - login: the logo springs in over a rotating mandala, and the title and card fade up in sequence
- **`LiveSellTab.kt`:** the success dialog uses `SuccessBurst` (gold when offline), the title is "Sale successful", and the amount counts up.
- **Admin (separate identity: navy and gold on ivory):**
  - `Theme.kt`: `BbtAdminTheme` (navy primary, gold secondary, ivory background), so all admin buttons and chips are navy/gold instead of saffron.
  - `AdminShell.kt`:
    - floating navy bottom bar with a **sliding gold pill**
    - slim navy top bar per screen (title and logout); hidden on the Dashboard
    - "More" chips are navy/gold (Reports, Books, Stalls, Profile; More now opens Reports first)
    - tabs slide by order
  - `AdminHomeTab.kt`, rewritten:
    - navy hero with greeting and **today's distribution** counting up (from `/reports/sales-summary` for the last 7 days), books and sales pills, and a **7-day gold bar chart** that grows in (today highlighted)
    - KPI tiles: open shifts with a live pulse, staff, stall stock, godown stock
    - **Needs attention** alerts: unpriced books, no open shift
    - **Manage** grid (8 shortcuts; the Books badge shows the unpriced count)
    - horizontal **stall carousel**: today's takings and an animated stock bar
    - profile header card
    - `AdminHomeTab`'s signature is now `(session, onRefresh, onLogout, onOpen: (AdminTab) -> Unit)`.
- Version 2.2.0 (15).

## Please (Cursor)
1. Run `./gradlew assembleRelease`. Fix trivial compile issues and list them. Likely spots:
   - the generic `slideByOrder()` extension
   - `listOf<@Composable (Modifier) -> Unit>` / `buildList` lambdas in the Home grids
   - `PathMeasure` import
   - deprecated icon warnings
2. Install 2.2.0 on the phone and check:
   - **Login:** the logo springs in and the card rises. The splash shows the rotating mandala.
   - **Seller Home:**
     - the wallet card total counts up and the shine passes
     - the Shift Active dot pulses
     - add a book, go Home, and the green cart strip appears; Continue opens Sell
     - every Quick action opens the right place; Returns appears only for a stall manager
   - **Seller nav:**
     - the selected pill animates and tabs slide left or right
     - the Scan halo breathes and the scanner slides up
     - the cart badge pops in
   - **Complete a cash sale:** the burst animation plays (ring, tick, confetti) with a haptic, and the amount counts up. Offline shows the gold variant.
   - **Admin:**
     - navy and gold everywhere (not saffron)
     - the gold pill slides between tabs
     - the Dashboard hero shows today's total and the 7-day bars
     - alerts open Books or Shifts
     - the carousel scrolls
     - other admin screens (Inventory, Staff, Shifts, Reports) still work and read well with the navy primary
   - Scrolling on a mid-range phone feels smooth (no jank on Home with the mandala and shine running).
3. Commit on `main`: `Phase 15: premium royal UI with motion, distinct seller/admin identity (2.2.0)`. Push only if the user asks.
4. Report with screenshots: seller Home, Sell success burst, admin Dashboard, admin inner screen, login.
