package utangpal;

import java.math.BigDecimal;
import java.sql.*;
import java.util.*;

public class Dao {
    /** Fixed monthly interest rate (%) for every loan. */
    public static final double MONTHLY_RATE = 5.0;

    public static List<Object[]> rows(String sql, Object... a) {
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < a.length; i++) ps.setObject(i + 1, a[i]);
            try (ResultSet rs = ps.executeQuery()) {
                int n = rs.getMetaData().getColumnCount();
                List<Object[]> out = new ArrayList<>();
                while (rs.next()) {
                    Object[] r = new Object[n];
                    for (int i = 0; i < n; i++) r[i] = rs.getObject(i + 1);
                    out.add(r);
                }
                return out;
            }
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }

    static int exec(String sql, Object... a) {
        try (Connection c = Db.get(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < a.length; i++) ps.setObject(i + 1, a[i]);
            return ps.executeUpdate();
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }

    private static String hash(String p) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(p.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) { throw new RuntimeException(e); }
    }
    public static boolean login(String u, String p) {
        return !rows("SELECT id FROM users WHERE username=? AND password_hash=?", u, hash(p)).isEmpty();
    }
    /** Returns false if the old password is wrong. */
    public static boolean changePassword(String u, String oldPass, String newPass) {
        return exec("UPDATE users SET password_hash=? WHERE username=? AND password_hash=?", hash(newPass), u, hash(oldPass)) == 1;
    }

    // ---- borrowers ----
    public static List<Object[]> borrowers() {
        return rows("SELECT id,student_no,full_name,course_year,email FROM borrowers ORDER BY full_name");
    }
    public static void addBorrower(String no, String name, String ys, String email) {
        exec("INSERT INTO borrowers(student_no,full_name,course_year,email) VALUES(?,?,?,?)", no, name, ys, email);
    }
    public static void updateBorrower(int id, String no, String name, String ys, String email) {
        exec("UPDATE borrowers SET student_no=?,full_name=?,course_year=?,email=? WHERE id=?", no, name, ys, email, id);
    }
    public static boolean hasLoans(int borrowerId) {
        return !rows("SELECT id FROM loans WHERE borrower_id=? LIMIT 1", borrowerId).isEmpty();
    }
    public static void deleteBorrower(int id) {
        exec("DELETE FROM borrowers WHERE id=? AND NOT EXISTS (SELECT 1 FROM loans WHERE borrower_id=?)", id, id);
    }

    // ---- fund sources ----
    /** id, name, description, total fund, lent out, collected, available */
    public static List<Object[]> funds() {
        return rows("SELECT id,name,description,total_amount,lent,collected," +
                "(total_amount-lent+collected-event_expenses) AS available FROM (" +
                "SELECT f.id,f.name,f.description,f.total_amount," +
                "IFNULL((SELECT SUM(l.amount) FROM loans l WHERE l.fund_id=f.id),0) AS lent," +
                "IFNULL((SELECT SUM(p.amount) FROM payments p JOIN loans l ON l.id=p.loan_id WHERE l.fund_id=f.id),0) AS collected," +
                "IFNULL((SELECT SUM(a.amount) FROM fund_expense_allocations a WHERE a.fund_id=f.id),0) AS event_expenses " +
                "FROM fund_sources f) t ORDER BY name");
    }
    public static double fundAvailable(int id) {
        for (Object[] r : funds()) if (((Number) r[0]).intValue() == id) return ((Number) r[6]).doubleValue();
        return 0;
    }
    public static BigDecimal totalFundAvailable() {
        BigDecimal total = BigDecimal.ZERO;
        for (Object[] r : funds()) total = total.add((BigDecimal) r[6]);
        return total;
    }
    public static BigDecimal totalEventExpenses() {
        return (BigDecimal) rows("SELECT IFNULL(SUM(amount),0) FROM fund_expenses").get(0)[0];
    }
    private static BigDecimal available(Connection c, int fundId) throws SQLException {
        String sql = "SELECT f.total_amount " +
                "- IFNULL((SELECT SUM(l.amount) FROM loans l WHERE l.fund_id=f.id),0) " +
                "+ IFNULL((SELECT SUM(p.amount) FROM payments p JOIN loans l ON l.id=p.loan_id WHERE l.fund_id=f.id),0) " +
                "- IFNULL((SELECT SUM(a.amount) FROM fund_expense_allocations a WHERE a.fund_id=f.id),0) " +
                "FROM fund_sources f WHERE f.id=?";
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, fundId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Fund source not found.");
                return rs.getBigDecimal(1);
            }
        }
    }
    /** Returns the current available balance while locking this fund for a spending transaction. */
    private static BigDecimal lockAndGetAvailable(Connection c, int fundId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM fund_sources WHERE id=? FOR UPDATE")) {
            ps.setInt(1, fundId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("Fund source not found.");
            }
        }
        return available(c, fundId);
    }
    /** Locks sources in ID order so pooled expenses and loans use a consistent balance. */
    private static Map<Integer, BigDecimal> lockAllFundBalances(Connection c) throws SQLException {
        Map<Integer, BigDecimal> balances = new LinkedHashMap<>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id FROM fund_sources ORDER BY id FOR UPDATE");
                ResultSet rs = ps.executeQuery()) {
            while (rs.next()) balances.put(rs.getInt(1), BigDecimal.ZERO);
        }
        for (Integer fundId : balances.keySet()) {
            balances.put(fundId, available(c, fundId));
        }
        return balances;
    }
    public static void addFund(String name, String desc, double amount) {
        exec("INSERT INTO fund_sources(name,description,total_amount) VALUES(?,?,?)", name, desc, amount);
    }
    public static void addToFund(int id, double amount) { exec("UPDATE fund_sources SET total_amount=total_amount+? WHERE id=?", amount, id); }
    public static void deleteFund(int id) { exec("DELETE FROM fund_sources WHERE id=?", id); }
    public static List<Object[]> fundExpenses() {
        return rows("SELECT e.id,e.event_name,e.description,e.amount,e.expense_date," +
                "IFNULL(a.allocations,'Pooled funds'),e.recorded_by " +
                "FROM fund_expenses e LEFT JOIN (" +
                "SELECT x.expense_id,GROUP_CONCAT(CONCAT(f.name,': PHP ',FORMAT(x.amount,2)) ORDER BY f.id SEPARATOR '; ') AS allocations " +
                "FROM fund_expense_allocations x JOIN fund_sources f ON f.id=x.fund_id GROUP BY x.expense_id" +
                ") a ON a.expense_id=e.id ORDER BY e.expense_date DESC,e.id DESC");
    }
    public static void recordFundExpense(String eventName, String description, double amount,
            java.sql.Date expenseDate, String recordedBy) {
        if (amount <= 0) throw new IllegalArgumentException("Expense amount must be greater than 0.");
        if (eventName == null || eventName.isBlank()) throw new IllegalArgumentException("Event name is required.");
        if (expenseDate == null) throw new IllegalArgumentException("Expense date is required.");
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                Map<Integer, BigDecimal> balances = lockAllFundBalances(c);
                BigDecimal available = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal remaining = BigDecimal.valueOf(amount);
                if (remaining.compareTo(available) > 0) {
                    throw new IllegalArgumentException("Insufficient funds. Available: PHP "
                            + String.format(java.util.Locale.US, "%,.2f", available.doubleValue()));
                }
                int expenseId;
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO fund_expenses(event_name,description,amount,expense_date,recorded_by) VALUES(?,?,?,?,?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, eventName.trim());
                    ps.setString(2, description == null || description.isBlank() ? null : description.trim());
                    ps.setDouble(3, amount);
                    ps.setDate(4, expenseDate);
                    ps.setString(5, recordedBy);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) throw new SQLException("Could not retrieve the new expense ID.");
                        expenseId = keys.getInt(1);
                    }
                }
                for (Map.Entry<Integer, BigDecimal> entry : balances.entrySet()) {
                    if (remaining.signum() == 0) break;
                    BigDecimal allocation = entry.getValue().max(BigDecimal.ZERO).min(remaining);
                    if (allocation.signum() == 0) continue;
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO fund_expense_allocations(expense_id,fund_id,amount) VALUES(?,?,?)")) {
                        ps.setInt(1, expenseId);
                        ps.setInt(2, entry.getKey());
                        ps.setBigDecimal(3, allocation);
                        ps.executeUpdate();
                    }
                    remaining = remaining.subtract(allocation);
                }
                if (remaining.signum() > 0) throw new SQLException("Could not allocate the full event expense.");
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    // ---- loans ----
    public static List<Object[]> loans() {
        return rows("SELECT id,full_name,fund_name,principal,interest,total,paid,balance,due_date,next_interest_date,status FROM v_loans ORDER BY due_date");
    }
    public static List<Object[]> loansFor(int borrowerId) {
        return rows("SELECT id,full_name,fund_name,principal,interest,total,paid,balance,due_date,next_interest_date,status FROM v_loans WHERE borrower_id=? ORDER BY due_date", borrowerId);
    }
    public static void addLoan(int borrowerId, int fundId, double amount, String due, String purpose) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                BigDecimal available = lockAndGetAvailable(c, fundId);
                if (BigDecimal.valueOf(amount).compareTo(available) > 0) {
                    throw new IllegalArgumentException("Insufficient funds. Available: PHP "
                            + String.format(java.util.Locale.US, "%,.2f", available.doubleValue()));
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "INSERT INTO loans(borrower_id,fund_id,amount,monthly_rate,date_lent,due_date,next_interest_date,purpose) " +
                        "VALUES(?,?,?,?,CURDATE(),?,DATE_ADD(CURDATE(),INTERVAL 1 MONTH),?)")) {
                    ps.setInt(1, borrowerId);
                    ps.setInt(2, fundId);
                    ps.setDouble(3, amount);
                    ps.setDouble(4, MONTHLY_RATE);
                    ps.setDate(5, java.sql.Date.valueOf(due));
                    ps.setString(6, purpose);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }
    /** name, email, balance, due_date, status */
    public static List<Object[]> loanInfo(int id) {
        return rows("SELECT full_name,email,balance,due_date,status FROM v_loans WHERE id=?", id);
    }
    /** Loans due within N days (or overdue): not yet reminded today and fewer than 3 failed tries today */
    public static List<Object[]> remindable(int days) {
        return rows("SELECT id FROM v_loans WHERE balance>0 AND due_date<=DATE_ADD(CURDATE(),INTERVAL ? DAY) " +
                    "AND id NOT IN (SELECT loan_id FROM notifications WHERE type='DUE_REMINDER' AND status='SENT' AND DATE(sent_at)=CURDATE()) " +
                    "AND (SELECT COUNT(*) FROM notifications f WHERE f.loan_id=v_loans.id AND f.type='DUE_REMINDER' AND f.status='FAILED' AND DATE(f.sent_at)=CURDATE())<3", days);
    }

    /** id, borrower, balance, due, days left: unpaid loans nga due karon hangtod N ka adlaw */
    public static List<Object[]> dueSoon(int days) {
        return rows("SELECT id,full_name,balance,due_date,DATEDIFF(due_date,CURDATE()) FROM v_loans " +
                    "WHERE balance>0 AND due_date>=CURDATE() AND due_date<=DATE_ADD(CURDATE(),INTERVAL ? DAY) ORDER BY due_date", days);
    }

    // ---- interest ----
    public static List<Object[]> dueInterest() {
        return rows("SELECT id FROM v_loans WHERE balance>0 AND next_interest_date<=CURDATE()");
    }
    /**
     * Moves next_interest_date forward and records the charge in ONE transaction, so a month is never lost.
     * Returns false if another PC already applied it (prevents double interest on LAN).
     */
    public static boolean chargeInterest(int loanId, java.sql.Date expected, double amount, double rate, double before) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try (PreparedStatement up = c.prepareStatement(
                         "UPDATE loans SET next_interest_date=DATE_ADD(next_interest_date,INTERVAL 1 MONTH) WHERE id=? AND next_interest_date=?");
                 PreparedStatement in = c.prepareStatement(
                         "INSERT INTO interest_charges(loan_id,amount,rate,balance_before,applied_on) VALUES(?,?,?,?,?)")) {
                up.setInt(1, loanId);
                up.setDate(2, expected);
                if (up.executeUpdate() != 1) { c.rollback(); return false; }
                in.setInt(1, loanId);
                in.setDouble(2, amount);
                in.setDouble(3, rate);
                in.setDouble(4, before);
                in.setDate(5, expected);
                in.executeUpdate();
                c.commit();
                return true;
            } catch (SQLException e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }
    public static List<Object[]> interestLog() {
        return rows("SELECT c.id,b.full_name,c.applied_on,c.balance_before,c.rate,c.amount FROM interest_charges c " +
                    "JOIN loans l ON l.id=c.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY c.id DESC");
    }

    // ---- payments ----
    public static List<Object[]> payments() {
        return rows("SELECT p.id,b.full_name,p.amount,p.method,p.reference,IF(p.verified,'YES','NO'),p.recorded_by,p.paid_at FROM payments p " +
                    "JOIN loans l ON l.id=p.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY p.id DESC");
    }
    public static void addPayment(int loanId, double amt, String method, String ref, boolean verified, String by) {
        exec("INSERT INTO payments(loan_id,amount,method,reference,verified,recorded_by) VALUES(?,?,?,?,?,?)", loanId, amt, method, ref, verified, by);
    }
    public static void deletePayment(int id) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int fundId;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT l.fund_id FROM payments p JOIN loans l ON l.id=p.loan_id WHERE p.id=? FOR UPDATE")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.commit();
                            return;
                        }
                        fundId = rs.getInt(1);
                    }
                }

                BigDecimal available = lockAndGetAvailable(c, fundId);
                BigDecimal paymentAmount;
                try (PreparedStatement ps = c.prepareStatement("SELECT amount FROM payments WHERE id=?")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.commit();
                            return;
                        }
                        paymentAmount = rs.getBigDecimal(1);
                    }
                }
                if (available.subtract(paymentAmount).signum() < 0) {
                    throw new IllegalArgumentException(
                            "Cannot delete this payment because the funds have already been lent or spent.");
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM payments WHERE id=?")) {
                    ps.setInt(1, id);
                    ps.executeUpdate();
                }
                c.commit();
            } catch (SQLException e) {
                c.rollback();
                throw e;
            } catch (RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException(e.getMessage(), e);
        }
    }

    // ---- notifications / stats ----
    public static void logNotif(int loanId, String type, String channel, String status) {
        exec("INSERT INTO notifications(loan_id,type,channel,status) VALUES(?,?,?,?)", loanId, type, channel, status);
    }
    public static List<Object[]> notifications() {
        return rows("SELECT n.id,b.full_name,n.type,n.channel,n.status,n.sent_at FROM notifications n " +
                    "JOIN loans l ON l.id=n.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY n.id DESC LIMIT 300");
    }
    /** total fund, lent out, collected, outstanding, overdue, event expenses */
    public static Object[] stats() {
        return rows("SELECT (SELECT IFNULL(SUM(total_amount),0) FROM fund_sources)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM loans)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM payments)," +
                    "IFNULL(SUM(CASE WHEN balance>0 THEN balance ELSE 0 END),0)," +
                    "IFNULL(SUM(CASE WHEN status='OVERDUE' THEN balance ELSE 0 END),0)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM fund_expenses) FROM v_loans").get(0);
    }
}
