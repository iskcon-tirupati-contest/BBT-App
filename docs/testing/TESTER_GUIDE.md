# BBT Application: guide for testers (testing period)

Thank you for testing! You are testing the **real BBT app** before it goes live. You will use **test places, test books and test accounts only**,
so real data stays untouched. Everything you create is wiped on launch day. Please try to break it.

## 1. Install
- Install **BBT Application** from the link you were sent (Play Store internal testing, or the APK).
- Allow **camera** and **location** when asked (needed for Open/Close Shift).

## Golden rules
- Work only with **Test Godown** and **Test Stall A / B / C**, and books starting with **TEST** (₹1 each).
- Payments are **real money at ₹1**. Pay with your own UPI; tell the coordinator if you want it refunded.
- The **TEST EMI Book (₹3,000)** is for ONE EMI test by the coordinator only, refunded right after. Never sell it otherwise.
- Admin testers: don't edit or delete real stalls, real books or real staff.

## 2. Your login
The coordinator gives you a username and password privately. Test accounts:

| Username | Role |
|---|---|
| (admin from coordinator) | Admin: everything |
| t_auditor | Auditor: reports, read-only |
| t_godown | Godown keeper: receive, dispatch, counts |
| t_manager_a / t_manager_b | Stall manager, Stall A / Stall B |
| t_seller1 … t_seller4 | Sellers, all stalls |

## 3. How to report a problem
Add a row to the **bug sheet** for every problem, even small ones. One problem per row.
- **Steps**: exactly what you tapped, in order. Someone else must be able to repeat it.
- **Expected / Actual**: what should have happened, and what really happened.
- **Screenshot or screen recording**: always if possible (recording is best for crashes).
- **Phone + Android version** and **app version** (Admin → Profile, or the Play Store page).
- Severity (the coordinator can change it):
  - **S1**: money/stock/attendance wrong, crash, data lost, can't sell
  - **S2**: something broken but there is another way
  - **S3**: works but confusing or slow
  - **S4**: looks wrong (spelling, alignment)

Crashes are also sent to us automatically, but please still report what you were doing.

When a bug is marked **Fixed-retest**, update the app and try it again. Write **Closed** if it is fixed, or re-open it with a note.

## 4. Daily checklists
Tick each line. If something fails, log it and carry on with the next line.

### Day 1: Login and setup (admin + everyone)
- [ ] Every account logs in; a wrong password is refused with a clear message
- [ ] Admin: create a new seller **with username starting t_** (e.g. t_extra1) linked to a test stall; fill personal details (date pickers), edit, deactivate, reactivate
- [ ] Admin: add a book **with SKU starting TST-** (e.g. TST-020, price ₹1), set a future price (Effective from), edit the title
- [ ] Admin: More → Stalls: pin **Test Stall A** and **B** where you are (radius 150 m); leave C unpinned
- [ ] Back button from every admin screen goes to Home; on Home, press back twice to exit
- [ ] Log out / log in again; close the app fully and reopen (still logged in)

### Day 2: Allocation and attendance
- [ ] Admin: Allocate today's morning and evening shifts on Stall A, B, C with 2 sellers each
- [ ] Seller: before the shift starts, Open Shift is locked with the unlock time shown
- [ ] Seller: during the shift, Open Shift → camera → photo has date/time/stall stamp → shift opens
- [ ] Open Shift 1 km away from a pinned stall is refused ("You are X km away")
- [ ] With a fake-GPS app turned on, Open Shift is refused
- [ ] Unpinned Stall C accepts any location
- [ ] A seller who hasn't opened cannot sell, even when a colleague opened
- [ ] After the shift end, Close Shift unlocks; the last person to close is asked to count cash/UPI
- [ ] Leave one shift open overnight: next morning it shows auto-closed and the person **absent**
- [ ] Admin → Allocate → Attendance shows IN/OUT photos, times and distance for everyone

### Day 3: Selling
- [ ] Cash sale; UPI QR sale (₹1, real payment); mixed cash + UPI (2 books: ₹1 + ₹1); EMI only by the coordinator with the TEST EMI Book, then refund
- [ ] Scan a book barcode to add it; change quantities; remove a line
- [ ] Discount within the limit works; above the limit is refused
- [ ] Share/print a receipt; open it from Sales history
- [ ] Void a sale while the shift is open (stock comes back); cannot void after close
- [ ] Return part of a sale and refund; stock and totals update
- [ ] Today's figures on Home match the sales you made

### Day 4: Offline and bad network
- [ ] Airplane mode: make 2 cash sales → they are kept → turn network on → they sync, no duplicates
- [ ] Turn network off in the middle of a UPI payment, then back on: no double sale, no lost sale
- [ ] Close the app during a sale: on reopening, the pending banner lets you finish it
- [ ] Slow network (2G / weak signal): the app stays usable, with clear messages

### Day 5: Inventory (godown keeper + stall manager)
- [ ] Receive a supply at the godown (several titles)
- [ ] Dispatch a challan to Stall B; Stall B receives all; another challan received partly
- [ ] Return books from a stall to the godown
- [ ] Stock count at Stall C with a few differences; submit; stock is adjusted
- [ ] Ledger for one title shows every movement and matches the stock number
- [ ] Low-stock report lists what the godown can send

### Day 6: Payroll and reports (admin + auditor)
- [ ] Payroll (More → Payroll): rules show ₹15,000, 15%, ₹1.5L, ÷2
- [ ] A seller's month credit = their shifts' sales ÷ 2 (only shifts they opened and closed)
- [ ] Change one person's salary and %; the row updates
- [ ] Seller Home shows the earnings card with progress to ₹1.5L
- [ ] Reports: Sales (try Today / 7 days / custom dates), Stock value, Low stock, Cash, UPI review, App errors
- [ ] Auditor can see reports but cannot change anything

### Day 7: Full-day simulation (everyone)
Run a whole day on 3 stalls: open shifts, about 30 bills per stall, a few returns, close shifts.
In the evening the admin checks:
- [ ] Sales total = cash counted + UPI received, per stall
- [ ] Stock: morning − sold + received − returned = evening, for 5 random titles
- [ ] Attendance shows exactly who was present
- [ ] Payroll credits match the shift sales ÷ 2

## 5. Phones we need covered
At least one tester on each: an old/cheap Android (8–9, 2 GB RAM), mid-range Android 11–12, a new Android 13–14,
a small screen, **large font** turned on in phone settings, and **battery saver** on.
