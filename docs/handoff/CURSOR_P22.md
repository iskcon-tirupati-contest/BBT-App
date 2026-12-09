# Phase 22 handoff: admin UI cleanup (app 2.9.0 / 29) — app only, no backend change

## What changed
- **Back button**: in admin, back from any tab goes to Home (top bar also has a back arrow); on Home, back twice within 2 s exits.
  Inventory sections go back to Stock first; stock count detail closes on back. Seller app: back from Sell/Stock/Sales goes to Home.
- **Date pickers everywhere (no typing)**: new `RoyalDateField` / `RoyalDateRange` in `AdminKit.kt`. Used in Reports (range + presets),
  staff editor (date of birth / resign / joining), book price "Effective from", seller Sales custom range.
- **Royal look**: admin theme now has gold outlines, warm white cards, rounded shapes and navy selected chips (`Theme.kt`);
  new top bar (back, serif title + subtitle, lotus, logout); navy message pill; gold-bar section titles; royal chips in inventory/location filters.
- **Rewritten screens**: Reports (icon tiles, auto-load with per-visit cache, hero + bar rows), Books (lazy list, search + filters,
  add/edit/price dialogs), Stalls & places (hero, place cards, per-stall radius + pin, rename dialog), Stock (lazy list, sticky filters).
- **Faster loading**: `refreshCore` fetches its 11 requests in parallel instead of one after another; Books/Stock use LazyColumn.

## Please (Cursor): build only (the user tests personally)
1. `./gradlew assembleRelease bundleRelease` (fix trivial compile errors only and list them); install the 2.9.0 APK;
   copy APK + AAB to `/home/radha/Desktop/BBT-Launch/`.
2. Commit everything on `main`: `Phase 22: royal admin cleanup, back navigation, date pickers, parallel loading (2.9.0)`. Do not push.
3. Report: build result, any compile fixes, artifact paths, commit hash.
