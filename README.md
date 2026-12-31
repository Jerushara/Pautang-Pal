# PautangPal - Student Loan and Interest Tracking System (JPCS-OCC)

Java Swing + MySQL. Event-driven (ActionListeners + javax.swing.Timer).

## Features
- Borrowers, Loans, Payments (CASH / GCASH with reference no.); staff loan receipt photos can be selected from a file or captured with a connected webcam
- Staff approval: staff (the treasurer, the vice president, and any other staff login) can add borrowers, issue loans (each with a photo of the receipt), and record payments received. Nothing they submit changes a balance until the admin opens **Approvals**, checks the receipt, and approves it; a rejection needs a reason. An approved entry is dated when it was submitted. The admin makes staff logins with **+ Staff Login** on that page
- Separate treasurer login: the treasurer also manages fund sources and event expenses; the admin (officer) also edits and deletes records, verifies payments, and sends notifications. Both see the dashboard, Transaction Logs (loans released, payments, funds added, event expenses), interest log, and audit log
- Audit Log: who (user ID and role) did what, to which record, when (with time zone), from where (IP address and device), old and new values, reason, and result. Covers logins, password changes and resets, borrowers, loans, payments, funds, expenses, interest, notices, and viewing or copying borrower records, including failed attempts
- Mistakes can be corrected: officers can edit or delete a loan, and the treasurer can edit or delete an event expense or correct a fund amount. A reason is required, and the audit log keeps the old and new values. A new loan amount also recalculates interest already charged; a loan with payments cannot be deleted
- Date and time are recorded for every transaction, and lists show the newest record first
- Search box and button on every record list
- No doubles: a borrower whose name or student ID already exists is refused
- Borrower form: student ID must look like `2024-33424`, middle initial is one letter, and names are capitalized automatically
- Clickable calendar date pickers for loan due dates and event expense dates
- JPCS Funds Sources: asa gikan ang budget (membership fees, event revenue...), Lent Out, Collected, Available
- One unified fund: all fund sources are added together, and loans and event expenses come from that total, with no fund source to choose. Event expenses are shown in a separate table below Fund Sources
- Monthly interest (fixed 5%) auto-applied by Timer sa unpaid balance; naa'y Interest Log
- Payments can be full or partial: choose the payment type when recording or submitting one. The rest stays owed, and a loan that is partly paid and not yet overdue shows as PARTIAL
- Change and receipts: type the cash handed over (such as a 1000 bill) and the form shows the change; only the amount being paid counts. After a confirmation the payment is saved and its receipt can be printed or saved as a PDF. A staff receipt says it is waiting for approval until the admin approves it, and can be opened again from **My Requests**
- Balance = principal + interest - verified payments (automatic, instant). A payment the admin records counts right away. Older payments saved as unverified lower the balance only after an officer clicks Verify Payment in Transaction Logs; until then monthly interest still counts the full balance
- Gmail notifications: near-due ug kung na-apply ang interest; naa'y Notifications Log
- Login protection: five consecutive incorrect passwords for an account trigger a five-minute cooldown
- Forgot-password recovery: emailed reset code or three configured recovery questions (offline, but still requires access to the MySQL database)
- LAN: daghang officer PC, usa ka MySQL

## Interest rule (gi-assume nako)
Matag bulan gikan sa petsa sa utang, ang interest = ang **karon nga unpaid balance** x rate. Compounding, hunong kung bayad na. Kung nakasira ang app sa daghang bulan, mo-catch up inig open.

## LAN setup
**Server PC** (naay XAMPP): 
1. Alamin ang IP: Command Prompt -> `ipconfig` -> IPv4 Address (pananglitan 192.168.1.10).
2. For a new installation, phpMyAdmin -> SQL tab, run `database/utangpal.sql`.
   For an existing installation, run the applicable safe migrations, including `database/add_login_cooldown.sql` for login lockouts. Run `database/add_fund_expenses.sql` if enabling pooled event expenses. Run `database/add_treasurer_audit.sql` once for the treasurer login and audit log (back up first; saved data is kept), then `database/upgrade_audit_log.sql` once for the full audit fields, then `database/add_payment_verification.sql` once so that only verified payments lower a balance, then `database/add_staff_approval.sql` once for staff logins and approvals. Update the app on every PC at the same time: an old version treats a staff login as an officer.
3. phpMyAdmin -> SQL tab, run:
   `CREATE USER 'officer'@'%' IDENTIFIED BY 'imong_password'; GRANT ALL ON utangpal.* TO 'officer'@'%'; FLUSH PRIVILEGES;`
4. Windows Firewall -> Inbound Rule -> Port 3306 (TCP) -> Allow.

Default logins are `admin` / `admin123` (officer) and `treasurer` / `treasurer123`. Change both passwords right after the first login. To make another account a treasurer: `UPDATE users SET role='TREASURER' WHERE username='...';` Every account with the `OFFICER` role is an admin and can approve; to turn one into staff, use `role='STAFF'`.

**Matag officer PC**: sa `config.properties`:
```
db.url=jdbc:mysql://192.168.1.10:3306/utangpal?useSSL=false&serverTimezone=Asia/Manila&connectionCollation=utf8mb4_unicode_ci
db.user=officer
db.pass=imong_password
engine.enabled=false
```
Ang **server PC lang** ang `engine.enabled=true` (siya ra ang mo-apply sa interest ug mo-send ug reminders).

Before password recovery can be used, each officer must sign in and open **Recovery Settings** to save three distinct questions and answers. A recovery email is optional for offline questions, but required for email reset codes. The offline option does not need internet; it still needs a working connection to the configured MySQL server.

## Limitations (sama sa doc)
- Walay GCash API: officer ang mo-verify sa receipt.
- Notifications kinahanglan ug internet.
- Walay member portal.
