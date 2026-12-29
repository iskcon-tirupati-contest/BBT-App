# Launch week: test, fix, launch (27 Dec 2026 to 1 Jan 2027)

The only plan for this week. Stall members start on **Friday 1 January**. All gaps closed by **Wednesday 30 December**.

## Rules
1. **One round at a time.** Test, fix, retest, then move on.
2. **No new features and no redesign before Friday.** Ideas go to "After launch" below. A redesign is allowed only when a
   seller cannot finish the job with the screen as it is.
3. **Test places only:** Test Godown, Test Stall A/B/C, `TST-` books, `t_` accounts. The go-live reset clears test history
   but keeps the current stock of real places, so testing at a real stall would leave wrong stock behind.
4. **Fix order:** S1 (money, stock or attendance wrong, crash, cannot sell) at once. S2 (broken, has a workaround) by
   Wednesday. S3 and S4 (confusing, looks) after launch.

## Schedule
| Day | Round | Modules |
|---|---|---|
| Sun 27 | 1. Setup and open shift | Login and staff, Books and prices, Shifts |
| Mon 28 | 2. Selling | Selling and payment |
| Tue 29 | 3. Closing and stock | Close shift, Restock and tickets, Godown inventory |
| Wed 30 | 4. Money check, then one full day from start to end | Reports, Payroll. Last fixes. Final build |
| Thu 31 | Rehearsal with the real sellers, then go-live reset and opening stock count | Only S1 fixes |
| Fri 1 | Launch | |

Purchasing and Online store get only a quick check on Wednesday. No stall member needs them on Friday.

## Loop for each round
1. The user runs the test cases on the phone and reports: `1.4 fail` with a screenshot. No need to explain passes.
2. Claude finds the cause and fixes all failures of the round together, with an automated test for money and stock bugs.
3. Cursor runs `docs/handoff/CURSOR_RELEASE.md`: release.
4. The user retests only the failed cases. All pass: next round.

## Round 1: Setup and open shift
Needs: admin login, seller login `t_seller1`, two phones or log out and in. If the seller's password is unknown, set a new one
in Staff Directory.

| # | Who | Do this | Must happen |
|---|---|---|---|
| 1.1 | Admin | Log in with a wrong password, then the right one | Wrong one is refused with a clear message; right one opens Home |
| 1.2 | Admin | Staff Directory: add seller `t_extra1`, works at Test Stall A, password of 5 letters | Refused: password needs at least 8 characters |
| 1.3 | Admin | Same again with an 8-character password | "Staff created", and `t_extra1` can log in |
| 1.4 | Admin | Switch `t_extra1` off, then try logging in as `t_extra1` | Login is refused |
| 1.5 | Admin | Books: TEST Book 1, price 1, Maximum price 1, Save | Red message: maximum must be more than the minimum. Cannot save |
| 1.6 | Admin | Maximum price 56, Save. Close and open the book again | "Saved", and it still shows 1 and 56 |
| 1.7 | Admin | TEST Book 2: add the barcode that belongs to another book | Refused, and it names the other book |
| 1.8 | Admin | Switch TEST Book 3 to not selling, then look for it as the seller; switch it back on | Hidden from the seller, then visible again |
| 1.9 | Admin | Books: check Poster and Back to Godhead | Prices 5 and 50, "Show in Available offers" is on |
| 1.10 | Seller | Log in with no shift given | Sell and Scan are grey and the reason is shown |
| 1.11 | Admin | Allocate: today, the shift running now, Test Stall A, add `t_seller1`, save | "Allocation saved", the stall shows 1 staff |
| 1.12 | Admin | Try to add `t_seller1` to Test Stall B in the same shift | Not possible: already at Test Stall A |
| 1.13 | Admin | Open yesterday's date | "Past date: view only" |
| 1.14 | Seller | Refresh Home, turn phone location off, Open Shift | Refused with a message about location |
| 1.15 | Seller | Location on, Open Shift with a photo | Shift opens, Sell and Scan work |
| 1.16 | Seller | Look for Close Shift before the end time (2 PM or 8 PM) | Not possible yet, and it shows the time it unlocks |
| 1.17 | Admin | Allocate: attendance for today | `t_seller1` is on duty with the right time and photo |

## Results
| Round | Failed | Fixed in | Retest |
|---|---|---|---|
| 1 | 1.1 to 1.4 passed. 1.5 to 1.17 not run yet | Staff and login fixes below (27 Dec) | 1.18 to 1.29 |

## Round 1 retest: staff and login fixes (27 Dec)
Run these after the release that contains migration 022, then continue with 1.5.

| # | Who | Do this | Must happen |
|---|---|---|---|
| 1.18 | Admin | Login page: tap Password, with the keyboard open | The Login button is visible above the keyboard |
| 1.19 | Admin | Add staff: only full name, mobile, username, password, role. Create staff | App stays open, back to the list, "Staff created". Required fields have a red * or "*", the others say (optional) |
| 1.20 | Admin | Add another with the same username | "Username ... is already taken", and the typed form is still there |
| 1.21 | Admin | Add staff with blood group Other (typed), marital status and dependents from the lists, a photo and a PDF | Created, and the profile shows the same values and both files open |
| 1.22 | Admin | In the staff list: open a person, Edit, Save, back, several times quickly | The app never closes |
| 1.23 | Staff | My profile: change the address, upload a certificate, Save | Saved, and still there after logging in again |
| 1.24 | Admin | Open that person, switch "Verified and locked" on | Missing papers are named before locking |
| 1.25 | Staff | My profile | Name, mobile, birth date, education, work, references and documents show a lock. Address and blood group can still be changed |
| 1.26 | Admin | Switch the lock off | The staff member can upload again |
| 1.27 | Godown, BBT admin | Open the profile from the top of the screen | Same profile page |
| 1.28 | Staff | Type something in My profile, press back | Asks before leaving |
| 1.29 | Admin | My profile: save your WhatsApp number. Log out, choose Mobile number, Get code on WhatsApp, stay in the app and do nothing | The six boxes fill by themselves, turn green, and you are logged in |
| 1.30 | Staff | Same, but tap Copy code and go back to the app | The code is filled and logs in |
| 1.31 | Staff | Type a wrong code | "Wrong code. 4 tries left" |

## Staff form and registration page (27 Dec, migration 023)

| # | Who | Do this | Must happen |
|---|---|---|---|
| 1.32 | Admin | Add staff: only username, password, role, full name, mobile | Created. No employee code and no "Works at" anywhere; date of joining is last and optional |
| 1.33 | Admin | Add another person with the same mobile | Refused, with the name of the person who has it. Also when that account is inactive |
| 1.34 | Staff | My profile: change the mobile to a number someone else has | "Another staff member already uses this mobile number" |
| 1.35 | Admin, staff | Tap the round photo in Add staff, the staff profile and My profile | Camera or gallery opens, and the photo shows in the circle and in the staff list |
| 1.36 | New person | Open brihatmridangavidyalaya.com/staff_registration, confirm the number, fill the form, send | "Your form is sent" |
| 1.37 | Admin | Wait up to a minute in the app | WhatsApp message, a message in the app, a red number on More and a card on Home |
| 1.38 | Admin | Staff, Pending approvals: open the person, check papers, choose a role, Approve | Account made, person gets a WhatsApp message |
| 1.39 | New person | Log in with the username and their own password, then by Mobile number | Both work, and the profile is verified and locked |
| 1.40 | Admin | Decline another registration with a reason | It leaves the list; the person sees the reason on the page and can send again |
| 1.41 | Everyone | Open the new app once and tap Allow for notifications | A bell on Home. Android 12 and older do not ask |
| 1.42 | Admin, seller | Admin puts the seller on a shift; the seller's app is closed | The phone rings within half a minute; a tap opens the app on Home |
| 1.43 | Admin | Allocate the same person for 3 days quickly | One message with all 3 shifts |
| 1.44 | Seller | Do not open a shift that has started | Reminder 30 minutes before, again 15 minutes after the start; the admin is told that the stall is not opened |
| 1.45 | Seller | Stay on duty until the shift ends | "Your shift is over": tap Close Shift |
| 1.46 | Seller, admin | Close a stall that sold books; pack; seller reports a missing book; admin answers | Admin, seller, admin, seller are told in this order, and each tap opens the right screen |
| 1.47 | BBT admin, admin | Send a purchase order for approval, approve it | Both are told |
| 1.48 | Anyone | Log out | The phone gets no more messages for that person |

## Before Friday (do not forget)
- [ ] Turn the stall distance check back on (`checkFence` in `backend/src/attendance.ts`) and pin every real stall.
- [ ] Every real seller has a login and the final build. Add their Gmail addresses to Play internal testing: production review can take days.
- [ ] Real books: prices, maximum prices, barcodes. Poster and Back to Godhead stock at each stall.
- [ ] Database backup, go-live reset (dry run first), then count the opening stock at real stalls.
- [ ] Real shifts allocated for Friday.
- [x] Mobile login: codes by WhatsApp through Exotel.
- [ ] Every real staff member has a 10-digit mobile number of their own (the app refuses a number that is already used).
- [ ] Play Console, Data safety: declare staff photos, ID documents, mobile number (login code by WhatsApp) the registration page and the notification ID (Device or other IDs, app functionality) before the next upload.
- [ ] Every stall phone: notifications allowed, battery "No restrictions" (Xiaomi, Redmi, Vivo, Oppo, Realme also Autostart).
- [x] Staff documents folder is part of the server backup.
- [x] A daily copy of the backup outside the server (this computer).
- [ ] Copy `/home/radha/bbt-backups` and other important files to a USB disk before changing the Windows partitions.

## After launch
- WhatsApp messages from the BBT number
- Restock in the web admin
- Automatic purchase order suggestions
