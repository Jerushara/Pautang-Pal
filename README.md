# PautangPal - Student Loan and Interest Tracking System (JPCS-OCC)

Java Swing + MySQL. Event-driven (ActionListeners + javax.swing.Timer).

## Features
- Borrowers, Loans, Payments (CASH / GCASH with reference no. + manual verification)
- JPCS Funds Sources: asa gikan ang budget (membership fees, event revenue...), Lent Out, Collected, Available
- Event fund expenses: record the event, amount, and date against pooled available funds; spending is automatically allocated across fund sources in ID order and shown in a separate table below Fund Sources
- Monthly interest (fixed 5%) auto-applied by Timer sa unpaid balance; naa'y Interest Log
- Balance = principal + interest - payments (automatic, instant)
- Gmail notifications: near-due ug kung na-apply ang interest; naa'y Notifications Log
- LAN: daghang officer PC, usa ka MySQL

## Interest rule (gi-assume nako)
Matag bulan gikan sa petsa sa utang, ang interest = ang **karon nga unpaid balance** x rate. Compounding, hunong kung bayad na. Kung nakasira ang app sa daghang bulan, mo-catch up inig open.

## LAN setup
**Server PC** (naay XAMPP): 
1. Alamin ang IP: Command Prompt -> `ipconfig` -> IPv4 Address (pananglitan 192.168.1.10).
2. For a new installation, phpMyAdmin -> SQL tab, run `database/utangpal.sql`.
   For an existing installation, run `database/add_fund_expenses.sql` instead. It safely enables pooled event expenses and carries forward existing expense allocations without dropping records.
3. phpMyAdmin -> SQL tab, run:
   `CREATE USER 'officer'@'%' IDENTIFIED BY 'imong_password'; GRANT ALL ON utangpal.* TO 'officer'@'%'; FLUSH PRIVILEGES;`
4. Windows Firewall -> Inbound Rule -> Port 3306 (TCP) -> Allow.

**Matag officer PC**: sa `config.properties`:
```
db.url=jdbc:mysql://192.168.1.10:3306/utangpal?useSSL=false&serverTimezone=Asia/Manila&connectionCollation=utf8mb4_unicode_ci
db.user=officer
db.pass=imong_password
engine.enabled=false
```
Ang **server PC lang** ang `engine.enabled=true` (siya ra ang mo-apply sa interest ug mo-send ug reminders).

## Limitations (sama sa doc)
- Walay GCash API: officer ang mo-verify sa receipt.
- Notifications kinahanglan ug internet.
- Walay member portal.
