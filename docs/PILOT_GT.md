# GT stall pilot runbook

The goal is to run one stall (GT) fully on the app for 2 weeks, then roll out to the other stalls.
Everything below uses features that are already live (app 1.7.x).

## Before day 1 (admin + godown keeper)
1. **Staff:** create the GT sellers and the GT stall manager with Staff → Bulk add staff (use the exact stall name). Give each person their own login and a private password. No shared logins.
2. **Incentive rate:** confirm the current rule is right. The rate is copied onto every shift when it opens.
3. **Prices:** More → Reports → Stock value. GT must show **0 units without price**. Fix any title with Books → set price.
4. **Stock count at GT:** Inventory → Counts → start at GT → enter shelf quantities → admin approves. The app's GT stock then matches the shelf on day 1.
5. **Barcodes:** godown keeper opens Inventory → Barcodes and works through "Stocked titles without a barcode", most units first. Tap a title, then scan that physical book. Aim for every title stocked at GT before day 1.
   - Books with no printed barcode: print your own labels (e.g. `BBT-0001`) and link them the same way.
   - Wrong link? Scan it → "Wrong book? Unlink this barcode".
6. **UPI:** decide between the stall QR (today's flow) and Razorpay.
   - Razorpay needs **live keys** on the server and the webhook added in the Razorpay Dashboard.
   - Test mode keys must not be used with real customers.
7. **Phones:** install the latest APK on every GT phone, log in once, and confirm Sell shows the GT stall. Pair the Bluetooth/USB scanner if you're using one.

## Every day
| When | Who | What |
|------|-----|------|
| Opening | Stall manager | Shifts → schedule (if not already) → add members → **Open shift** |
| Any time | Godown keeper | Dispatch to GT from the Low stock report (Reports → Low stock, GT) |
| On arrival | GT seller | Stock → Incoming challans → **Receive all**, or **Report shortage** with what actually arrived |
| Selling | Sellers | Sell: scan or search → Cash (enter amount received, give the change shown) or UPI |
| Mistake | Seller who made the sale | Reports → Sales history → open the sale → **Void this sale**, with a reason (only while the shift is open) |
| Closing | Stall manager | Count cash, read the UPI total → close shift with counted cash and declared UPI |
| After closing | Admin | Shifts → approve. Reports → Cash differences (only shifts with a difference) → follow up the same day |

## Weekly
- Reports → Sales (7 days, GT) and top titles → plan the godown dispatch.
- Reports → UPI review → resolve anything listed (refund in the Razorpay dashboard, or record it).
- Spot-check 10 titles: shelf count vs app (Inventory → Stock). If they're off, run a count for those titles.

## Success criteria for rollout
- Every GT sale goes through the app. No paper-only sales.
- Cash differences at shift close are ₹0, or explained, on at least 90% of shifts.
- The end-of-pilot stock count at GT matches the app within 1% of units.
- Sellers can complete a scanned cash sale in under 20 seconds.

## Known limits (not built yet)
- No printed or shared customer receipt.
- No offline selling: one sale can wait to sync, but the phone needs internet to start the next one.
- Part-returns of a sale aren't supported. Void the whole sale while the shift is open and ring it again.
