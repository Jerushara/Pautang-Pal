package utangpal;

import java.math.BigDecimal;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

public class Dao {
    /** Fixed monthly interest rate (%) for every loan. */
    public static final double MONTHLY_RATE = 5.0;
    private static final SecureRandom RECOVERY_RANDOM = new SecureRandom();
    private static final int RECOVERY_HASH_ITERATIONS = 120_000;
    private static final int LOGIN_MAX_FAILURES = 5;
    private static final int LOGIN_LOCK_MINUTES = 5;

    public enum LoginStatus { SUCCESS, INVALID_CREDENTIALS, LOCKED }
    public record LoginResult(LoginStatus status, int retryAfterSeconds) {}

    /** Signed-in account, set by a successful login. */
    static String actor = "";
    static boolean treasurer;
    /** Officer account. Everyone else, the treasurer included, submits loans and payments for approval. */
    static boolean admin;
    private static void adminOnly() {
        if (!admin) throw new IllegalStateException("Only the admin can do this.");
    }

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
        try (Connection c = Db.get()) { return exec(c, sql, a); }
        catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }
    private static int exec(Connection c, String sql, Object... a) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < a.length; i++) ps.setObject(i + 1, a[i]);
            return ps.executeUpdate();
        }
    }

    // ---- audit log ----
    /** One audit entry. A record ending in "#" gets the ID of the row that was just inserted. */
    private record Entry(String user, String action, String record, String details, String before, String after, String reason) {
        Entry(String user, String action, String record, String details) { this(user, action, record, details, "", "", ""); }
        Entry changed(String before, String after) { return new Entry(user, action, record, details, before, after, reason); }
        Entry because(String reason) { return new Entry(user, action, record, details, before, after, reason); }
    }
    private static final String SYSTEM = "SYSTEM";   // work the app does by itself (interest, automatic reminders)
    private static String ip, device;

    /** This PC's address on the network that reaches the database. */
    private static synchronized void locate() {
        if (ip != null) return;
        try { device = java.net.InetAddress.getLocalHost().getHostName(); }
        catch (java.net.UnknownHostException e) { device = "unknown"; }
        try (java.net.DatagramSocket s = new java.net.DatagramSocket()) {
            java.util.regex.Matcher host = java.util.regex.Pattern.compile("//([^:/?]+)").matcher(Config.get("db.url"));
            java.net.InetAddress db = java.net.InetAddress.getByName(host.find() ? host.group(1) : "localhost");
            s.connect(db, 3306);   // only picks the network route; nothing is sent
            ip = (db.isLoopbackAddress() ? java.net.InetAddress.getLocalHost() : s.getLocalAddress()).getHostAddress();
        } catch (java.io.IOException | java.io.UncheckedIOException e) { ip = "unknown"; }
    }

    private static String cut(String s, int max) { return s == null ? "" : s.length() > max ? s.substring(0, max) : s; }

    private static void audit(Connection c, Entry e, boolean ok) throws SQLException {
        locate();
        Integer id = null;
        // A mistyped username may really be a password, so what was typed is not kept.
        String name = SYSTEM.equals(e.user) ? SYSTEM : "(unknown account)", role = SYSTEM.equals(e.user) ? SYSTEM : null;
        if (role == null) try (PreparedStatement ps = c.prepareStatement("SELECT id,username,role FROM users WHERE username=?")) {
            ps.setString(1, e.user);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) { id = rs.getInt(1); name = rs.getString(2); role = rs.getString(3); }
            }
        }
        String record = e.record;
        if (record.equals("User")) record = id == null ? "" : "User #" + id;
        if (record.endsWith("#")) record = ok ? record + lastId(c) : record.substring(0, record.length() - 1).trim();
        exec(c, "INSERT INTO audit_log(username,user_id,role,action,record_ref,details,old_values,new_values,reason,ip_address,device,result) " +
                "VALUES(?,?,?,?,?,?,?,?,?,?,?,?)", name, id, role, e.action, cut(record, 60), cut(e.details, 500), cut(e.before, 500),
                cut(e.after, 500), cut(e.reason, 255), cut(ip, 45), cut(device, 100), ok ? "SUCCESS" : "FAILED");
    }
    private static long lastId(Connection c) throws SQLException {
        try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT LAST_INSERT_ID()")) {
            rs.next();
            return rs.getLong(1);
        }
    }
    /** Logs a failure on its own connection, because the failed change itself was rolled back. */
    private static void failed(Entry e, Exception why) {
        Entry f = new Entry(e.user, e.action, e.record, (e.details.isEmpty() ? "" : e.details + ": ") + why.getMessage(), e.before, e.after, e.reason);
        try (Connection c = Db.get()) { audit(c, f, false); }
        catch (SQLException ex) { System.err.println("Could not write to the audit log: " + ex.getMessage()); }
    }

    private interface Work<T> { T run(Connection c) throws SQLException; }
    /** Runs a change and its audit entry as one transaction; if it fails, nothing is saved except a FAILED entry. */
    private static <T> T tx(Entry attempt, Work<T> work) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException | RuntimeException e) {
            failed(attempt, e);
            throw e instanceof RuntimeException r ? r : new RuntimeException(e.getMessage(), e);
        }
    }
    /** One statement plus its audit entry. */
    private static int audited(Entry entry, String sql, Object... a) {
        return tx(entry, c -> {
            int n = exec(c, sql, a);
            if (n > 0) audit(c, entry, true);
            return n;
        });
    }
    /** For actions that change no data, such as viewing records. */
    public static void log(String action, String record, String details) {
        try (Connection c = Db.get()) { audit(c, new Entry(actor, action, record, details), true); }
        catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }
    static void logAccount(String username, String action, String details, Exception failure) {
        Entry e = new Entry(username, action, "User", details);
        if (failure != null) { failed(e, failure); return; }
        try (Connection c = Db.get()) { audit(c, e, true); }
        catch (SQLException ex) { throw new RuntimeException(ex.getMessage(), ex); }
    }
    public static void logout() { log("LOG OUT", "User", ""); }
    // shortcut: loads and searches only the newest 2000 entries, page through the table if older ones are needed
    public static List<Object[]> auditLog() {
        List<Object[]> out = rows("SELECT id,id,UNIX_TIMESTAMP(created_at),IF(user_id IS NULL,username,CONCAT(username,' (ID ',user_id,')'))," +
                "role,action,record_ref,result,old_values,new_values,reason,details,ip_address,device FROM audit_log ORDER BY id DESC LIMIT 2000");
        java.time.format.DateTimeFormatter f = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx");
        for (Object[] r : out) r[2] = java.time.Instant.ofEpochSecond(((Number) r[2]).longValue()).atZone(java.time.ZoneId.systemDefault()).format(f);
        return out;
    }
    private static final java.util.regex.Pattern PHP = java.util.regex.Pattern.compile("PHP ([\\d,]+\\.\\d\\d)");
    /**
     * Money movements, newest first: row no., date and time, type, amount, recorded by, details.
     * The audit log covers everything since it was introduced; records older than its first entry come from their own tables.
     */
    // shortcut: loads and searches only the newest 2000 entries, page through them if older ones are needed
    public static List<Object[]> transactions() {
        String since = "(SELECT MIN(created_at) FROM audit_log)", at = "'%Y-%m-%d %H:%i'";
        List<Object[]> out = rows("SELECT id,DATE_FORMAT(created_at," + at + ") AS happened,CASE action " +
                "WHEN 'ADD FUND SOURCE' THEN 'Fund source added' WHEN 'ADD FUNDS' THEN 'Funds added' " +
                "WHEN 'DELETE FUND SOURCE' THEN 'Fund source deleted' WHEN 'NEW LOAN' THEN 'Loan released' " +
                "WHEN 'RECORD PAYMENT' THEN 'Payment' WHEN 'DELETE PAYMENT' THEN 'Payment deleted' " +
                "WHEN 'VERIFY PAYMENT' THEN 'Payment verified' WHEN 'EDIT LOAN' THEN 'Loan corrected' WHEN 'DELETE LOAN' THEN 'Loan deleted' " +
                "WHEN 'EDIT EVENT EXPENSE' THEN 'Event expense corrected' WHEN 'DELETE EVENT EXPENSE' THEN 'Event expense deleted' " +
                "WHEN 'CORRECT FUND AMOUNT' THEN 'Fund amount corrected' ELSE 'Event expense' END," +
                "NULL AS amount,username,details FROM audit_log WHERE result='SUCCESS' AND action IN " +
                "('ADD FUND SOURCE','ADD FUNDS','DELETE FUND SOURCE','NEW LOAN','RECORD PAYMENT','DELETE PAYMENT','EVENT EXPENSE'," +
                "'VERIFY PAYMENT','EDIT LOAN','DELETE LOAN','EDIT EVENT EXPENSE','DELETE EVENT EXPENSE','CORRECT FUND AMOUNT') " +
                "UNION ALL SELECT 0,DATE_FORMAT(p.paid_at," + at + "),'Payment',p.amount,p.recorded_by," +
                "CONCAT(p.method,IF(IFNULL(p.reference,'')='','',CONCAT(' ref ',p.reference)),' for loan #',l.id,' of ',b.full_name,IF(p.verified,'',', not verified')) " +
                "FROM payments p JOIN loans l ON l.id=p.loan_id JOIN borrowers b ON b.id=l.borrower_id WHERE p.paid_at<" + since +
                " UNION ALL SELECT 0,IF(l.created_at IS NULL,DATE_FORMAT(l.date_lent,'%Y-%m-%d'),DATE_FORMAT(l.created_at," + at + "))," +
                "'Loan released',l.amount,NULL,CONCAT(b.full_name,' from ',f.name,', due ',l.due_date) " +
                "FROM loans l JOIN borrowers b ON b.id=l.borrower_id JOIN fund_sources f ON f.id=l.fund_id " +
                "WHERE l.created_at IS NULL OR l.created_at<" + since +
                " UNION ALL SELECT 0,DATE_FORMAT(e.created_at," + at + "),'Event expense',e.amount,e.recorded_by," +
                "CONCAT(e.event_name,', dated ',e.expense_date) FROM fund_expenses e WHERE e.created_at<" + since +
                // An old fund's total also holds later additions and corrections, which have their own entries above.
                " UNION ALL SELECT 0,DATE_FORMAT(f.created_at," + at + "),'Fund source added',f.total_amount-IFNULL((" +
                "SELECT SUM(CAST(REPLACE(SUBSTRING_INDEX(SUBSTRING(a.details,5),' ',1),',','') AS DECIMAL(12,2))) FROM audit_log a " +
                "WHERE a.result='SUCCESS' AND a.action='ADD FUNDS' AND SUBSTRING(a.details,LOCATE(' to ',a.details)+4)=f.name),0)-IFNULL((" +
                "SELECT SUM(CAST(REPLACE(SUBSTRING(a.new_values,13),',','') AS DECIMAL(12,2))-CAST(REPLACE(SUBSTRING(a.old_values,13),',','') AS DECIMAL(12,2))) " +   // "Amount: PHP 1,234.00"
                "FROM audit_log a WHERE a.result='SUCCESS' AND a.action='CORRECT FUND AMOUNT' AND a.record_ref=CONCAT('Fund source #',f.id)),0),NULL,f.name " +
                "FROM fund_sources f WHERE f.created_at<" + since +
                " ORDER BY happened DESC,id DESC LIMIT 2000");
        int no = out.size();
        for (Object[] r : out) {
            r[0] = no--;
            if (r[3] != null) continue;
            // Every audited amount is written "PHP 1,234.00"; a new fund's name comes before its amount.
            java.util.regex.Matcher m = PHP.matcher(r[5].toString());
            while (m.find()) {
                r[3] = new BigDecimal(m.group(1).replace(",", ""));
                if (!"Fund source added".equals(r[2])) break;
            }
        }
        return out;
    }
    private static String loanLabel(int loanId) {
        List<Object[]> r = loanInfo(loanId);
        return "loan #" + loanId + (r.isEmpty() ? "" : " of " + r.get(0)[0]);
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
        return loginWithCooldown(u, p).status() == LoginStatus.SUCCESS;
    }

    public static LoginResult loginWithCooldown(String username, String password) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int userId, failedAttempts;
                String storedHash, storedName;
                String role;
                Timestamp lockedUntil;
                // Stops here if add_payment_verification.sql was not run: balances would not match the funds.
                try (Statement st = c.createStatement()) { st.execute("SELECT pending FROM v_loans LIMIT 0"); }
                try (Statement st = c.createStatement()) { st.execute("SELECT status FROM approval_requests LIMIT 0"); }   // add_staff_approval.sql
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT id,password_hash,login_failed_attempts,login_locked_until,username,role " +
                        "FROM users WHERE username=? FOR UPDATE")) {
                    ps.setString(1, username);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            audit(c, new Entry(username, "LOG IN", "User", "No account has this username"), false);
                            c.commit();
                            return new LoginResult(LoginStatus.INVALID_CREDENTIALS, 0);
                        }
                        userId = rs.getInt(1);
                        storedHash = rs.getString(2);
                        failedAttempts = rs.getInt(3);
                        lockedUntil = rs.getTimestamp(4);
                        storedName = rs.getString(5);
                        role = rs.getString(6);
                    }
                }

                LocalDateTime now = LocalDateTime.now();
                if (lockedUntil != null && lockedUntil.toLocalDateTime().isAfter(now)) {
                    int secondsLeft = (int) Math.max(1,
                            (lockedUntil.getTime() - System.currentTimeMillis() + 999) / 1000);
                    audit(c, new Entry(storedName, "LOG IN", "User", "Account is temporarily locked"), false);
                    c.commit();
                    return new LoginResult(LoginStatus.LOCKED, secondsLeft);
                }
                if (lockedUntil != null) failedAttempts = 0;

                if (storedHash.equals(hash(password == null ? "" : password))) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE users SET login_failed_attempts=0,login_locked_until=NULL WHERE id=?")) {
                        ps.setInt(1, userId);
                        ps.executeUpdate();
                    }
                    audit(c, new Entry(storedName, "LOG IN", "User", ""), true);
                    c.commit();
                    actor = storedName;
                    treasurer = "TREASURER".equals(role);
                    admin = "OFFICER".equals(role);
                    return new LoginResult(LoginStatus.SUCCESS, 0);
                }

                failedAttempts++;
                Timestamp nextLock = failedAttempts >= LOGIN_MAX_FAILURES
                        ? Timestamp.valueOf(now.plusMinutes(LOGIN_LOCK_MINUTES)) : null;
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE users SET login_failed_attempts=?,login_locked_until=? WHERE id=?")) {
                    ps.setInt(1, Math.min(failedAttempts, LOGIN_MAX_FAILURES));
                    ps.setTimestamp(2, nextLock);
                    ps.setInt(3, userId);
                    ps.executeUpdate();
                }
                audit(c, new Entry(storedName, "LOG IN", "User", "Wrong password" + (nextLock != null ? ". Account locked for " + LOGIN_LOCK_MINUTES + " minutes" : "")), false);
                c.commit();
                if (nextLock != null) {
                    return new LoginResult(LoginStatus.LOCKED, LOGIN_LOCK_MINUTES * 60);
                }
                return new LoginResult(LoginStatus.INVALID_CREDENTIALS, 0);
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
    /** Returns false if the old password is wrong. */
    public static boolean changePassword(String u, String oldPass, String newPass) {
        Entry e = new Entry(u, "CHANGE PASSWORD", "User", "");
        boolean ok = audited(e, "UPDATE users SET password_hash=?,login_failed_attempts=0,login_locked_until=NULL " +
                "WHERE username=? AND password_hash=?", hash(newPass), u, hash(oldPass)) == 1;
        if (!ok) failed(e, new Exception("Wrong current password"));
        return ok;
    }

    /** Email on file for a username ("" if none or unknown user). */
    public static String userEmail(String username) {
        List<Object[]> r = rows("SELECT email FROM users WHERE username=?", username);
        return r.isEmpty() || r.get(0)[0] == null ? "" : r.get(0)[0].toString().trim();
    }
    /** Sets a new password without the old one (only used after the emailed code was verified). */
    public static boolean resetPassword(String username, String newPass) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int userId;
                try (PreparedStatement ps = c.prepareStatement("SELECT id FROM users WHERE username=? FOR UPDATE")) {
                    ps.setString(1, username);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.commit();
                            return false;
                        }
                        userId = rs.getInt(1);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement(
                        "UPDATE users SET password_hash=?,login_failed_attempts=0,login_locked_until=NULL WHERE id=?")) {
                    ps.setString(1, hash(newPass));
                    ps.setInt(2, userId);
                    ps.executeUpdate();
                }
                clearRecoveryLock(c, userId);
                audit(c, new Entry(username, "RESET PASSWORD", "User", "By emailed code"), true);
                c.commit();
                return true;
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

    private static void clearRecoveryLock(Connection c, int userId) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "UPDATE user_recovery_questions SET failed_attempts=0,locked_until=NULL WHERE user_id=?")) {
            ps.setInt(1, userId);
            ps.executeUpdate();
        }
    }

    public static List<String> recoveryQuestions(String username) {
        List<Object[]> rows = rows("SELECT r.question1,r.question2,r.question3 FROM users u " +
                "JOIN user_recovery_questions r ON r.user_id=u.id WHERE u.username=?", username);
        if (rows.isEmpty()) return List.of();
        return Arrays.asList(rows.get(0)[0].toString(), rows.get(0)[1].toString(), rows.get(0)[2].toString());
    }

    public static void saveRecoverySettings(String username, String currentPassword, String email,
            String[] questions, String[] answers) {
        validateRecoverySettings(email, questions, answers);
        String oldEmail = userEmail(username), newEmail = email == null ? "" : email.trim();
        byte[][] salts = new byte[3][];
        byte[][] answerHashes = new byte[3][];
        for (int i = 0; i < 3; i++) {
            salts[i] = new byte[16];
            RECOVERY_RANDOM.nextBytes(salts[i]);
            answerHashes[i] = recoveryAnswerHash(answers[i], salts[i]);
        }

        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int userId;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT id FROM users WHERE username=? AND password_hash=? FOR UPDATE")) {
                    ps.setString(1, username);
                    ps.setString(2, hash(currentPassword));
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            IllegalArgumentException wrong = new IllegalArgumentException("The current password is incorrect.");
                            logAccount(username, "CHANGE RECOVERY SETTINGS", "", wrong);
                            throw wrong;
                        }
                        userId = rs.getInt(1);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE users SET email=? WHERE id=?")) {
                    if (email == null || email.isBlank()) ps.setNull(1, java.sql.Types.VARCHAR);
                    else ps.setString(1, email.trim());
                    ps.setInt(2, userId);
                    ps.executeUpdate();
                }
                boolean configured;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT user_id FROM user_recovery_questions WHERE user_id=? FOR UPDATE")) {
                    ps.setInt(1, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        configured = rs.next();
                    }
                }
                if (configured) {
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE user_recovery_questions SET question1=?,question2=?,question3=?," +
                            "answer1_salt=?,answer1_hash=?,answer2_salt=?,answer2_hash=?,answer3_salt=?,answer3_hash=?," +
                            "failed_attempts=0,locked_until=NULL WHERE user_id=?")) {
                        bindRecoveryValues(ps, questions, salts, answerHashes, userId, false);
                        ps.executeUpdate();
                    }
                } else {
                    try (PreparedStatement ps = c.prepareStatement(
                            "INSERT INTO user_recovery_questions(user_id,question1,question2,question3," +
                            "answer1_salt,answer1_hash,answer2_salt,answer2_hash,answer3_salt,answer3_hash) " +
                            "VALUES(?,?,?,?,?,?,?,?,?,?)")) {
                        bindRecoveryValues(ps, questions, salts, answerHashes, userId, true);
                        ps.executeUpdate();
                    }
                }
                Entry e = new Entry(username, "CHANGE RECOVERY SETTINGS", "User", "Recovery questions saved");
                audit(c, oldEmail.equals(newEmail) ? e : e.changed("Recovery email: " + oldEmail, "Recovery email: " + newEmail), true);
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

    private static void bindRecoveryValues(PreparedStatement ps, String[] questions, byte[][] salts,
            byte[][] hashes, int userId, boolean includeUserId) throws SQLException {
        int i = 1;
        if (includeUserId) ps.setInt(i++, userId);
        for (String question : questions) ps.setString(i++, question.trim());
        for (int answer = 0; answer < 3; answer++) {
            ps.setBytes(i++, salts[answer]);
            ps.setBytes(i++, hashes[answer]);
        }
        if (!includeUserId) ps.setInt(i, userId);
    }

    private static void validateRecoverySettings(String email, String[] questions, String[] answers) {
        if (questions == null || answers == null || questions.length != 3 || answers.length != 3) {
            throw new IllegalArgumentException("Enter all three recovery questions and answers.");
        }
        if (email != null && !email.isBlank()
                && !email.trim().matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) {
            throw new IllegalArgumentException("Enter a valid recovery email address or leave it blank.");
        }
        if (email != null && email.trim().length() > 120) {
            throw new IllegalArgumentException("Recovery email must be 120 characters or fewer.");
        }
        String[] normalizedQuestions = new String[3];
        for (int i = 0; i < 3; i++) {
            if (questions[i] == null || questions[i].isBlank() || questions[i].trim().length() > 200) {
                throw new IllegalArgumentException("Each recovery question must be 1-200 characters.");
            }
            if (answers[i] == null || normalizeRecoveryAnswer(answers[i]).isEmpty()) {
                throw new IllegalArgumentException("All three recovery answers are required.");
            }
            normalizedQuestions[i] = questions[i].trim().toLowerCase(Locale.ROOT);
        }
        if (normalizedQuestions[0].equals(normalizedQuestions[1])
                || normalizedQuestions[0].equals(normalizedQuestions[2])
                || normalizedQuestions[1].equals(normalizedQuestions[2])) {
            throw new IllegalArgumentException("Use three different recovery questions.");
        }
    }

    private static String normalizeRecoveryAnswer(String answer) {
        return Normalizer.normalize(answer, Normalizer.Form.NFKC).trim().replaceAll("\\s+", " ")
                .toLowerCase(Locale.ROOT);
    }

    private static byte[] recoveryAnswerHash(String answer, byte[] salt) {
        char[] chars = normalizeRecoveryAnswer(answer).toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, RECOVERY_HASH_ITERATIONS, 256);
        Arrays.fill(chars, '\0');
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Could not verify recovery answers.", e);
        } finally {
            spec.clearPassword();
        }
    }

    /** Returns true only when all three answers match and the password reset succeeds. */
    public static boolean resetPasswordWithRecovery(String username, String[] answers, String newPass) {
        if (answers == null || answers.length != 3) throw new IllegalArgumentException("Answer all three questions.");
        if (newPass == null || newPass.length() < 8) throw new IllegalArgumentException("Password must be at least 8 characters.");
        for (String answer : answers) {
            if (answer == null || normalizeRecoveryAnswer(answer).isEmpty()) {
                throw new IllegalArgumentException("Enter an answer for all three questions.");
            }
        }
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int userId, failedAttempts;
                byte[][] salts = new byte[3][];
                byte[][] storedHashes = new byte[3][];
                Timestamp lockedUntil;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT u.id,r.answer1_salt,r.answer1_hash,r.answer2_salt,r.answer2_hash," +
                        "r.answer3_salt,r.answer3_hash,r.failed_attempts,r.locked_until " +
                        "FROM users u JOIN user_recovery_questions r ON r.user_id=u.id " +
                        "WHERE u.username=? FOR UPDATE")) {
                    ps.setString(1, username);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.commit();
                            return false;
                        }
                        userId = rs.getInt(1);
                        salts[0] = rs.getBytes(2);
                        storedHashes[0] = rs.getBytes(3);
                        salts[1] = rs.getBytes(4);
                        storedHashes[1] = rs.getBytes(5);
                        salts[2] = rs.getBytes(6);
                        storedHashes[2] = rs.getBytes(7);
                        failedAttempts = rs.getInt(8);
                        lockedUntil = rs.getTimestamp(9);
                    }
                }
                LocalDateTime now = LocalDateTime.now();
                if (lockedUntil != null && lockedUntil.toLocalDateTime().isAfter(now)) {
                    logAccount(username, "RESET PASSWORD", "By recovery questions", new Exception("Recovery is temporarily locked"));
                    throw new IllegalStateException("Recovery is temporarily locked until " + lockedUntil.toLocalDateTime() + ".");
                }
                if (lockedUntil != null) failedAttempts = 0;
                boolean valid = MessageDigest.isEqual(recoveryAnswerHash(answers[0], salts[0]), storedHashes[0])
                        & MessageDigest.isEqual(recoveryAnswerHash(answers[1], salts[1]), storedHashes[1])
                        & MessageDigest.isEqual(recoveryAnswerHash(answers[2], salts[2]), storedHashes[2]);
                if (!valid) {
                    int nextAttempts = failedAttempts + 1;
                    Timestamp nextLock = nextAttempts >= 5 ? Timestamp.valueOf(now.plusMinutes(15)) : null;
                    try (PreparedStatement ps = c.prepareStatement(
                            "UPDATE user_recovery_questions SET failed_attempts=?,locked_until=? WHERE user_id=?")) {
                        ps.setInt(1, nextAttempts);
                        ps.setTimestamp(2, nextLock);
                        ps.setInt(3, userId);
                        ps.executeUpdate();
                    }
                    audit(c, new Entry(username, "RESET PASSWORD", "User", "By recovery questions. Wrong answers"
                            + (nextLock != null ? ". Recovery locked for 15 minutes" : "")), false);
                    c.commit();
                    return false;
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE users SET password_hash=? WHERE id=?")) {
                    ps.setString(1, hash(newPass));
                    ps.setInt(2, userId);
                    ps.executeUpdate();
                }
                clearRecoveryLock(c, userId);
                audit(c, new Entry(username, "RESET PASSWORD", "User", "By recovery questions"), true);
                c.commit();
                return true;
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

    // ---- borrowers ----
    public static List<Object[]> borrowers() {
        return rows("SELECT id,student_no,full_name,course_year,email,created_at FROM borrowers ORDER BY id DESC");
    }
    public static void addBorrower(String no, String name, String ys, String email) {
        saveBorrower(-1, no, name, ys, email, "");
    }
    public static void updateBorrower(int id, String no, String name, String ys, String email, String reason) {
        adminOnly();
        saveBorrower(id, no, name, ys, email, reason);
    }
    /** Ignores case, spaces and punctuation, so "2021-001" and "2021 001" count as the same. */
    static String dupKey(Object v) {
        return v == null ? "" : v.toString().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
    /** id < 0 adds. Refuses a name or student ID that another borrower already has. */
    private static void saveBorrower(int id, String no, String name, String ys, String email, String reason) {
        Entry attempt = new Entry(actor, id < 0 ? "ADD BORROWER" : "EDIT BORROWER", "Borrower #" + (id < 0 ? "" : id), name).because(reason);
        tx(attempt, c -> {
            String nameKey = dupKey(name), noKey = dupKey(no);
            String[] now = {name, no, ys, email}, was = null;
            List<Object[]> others = new ArrayList<>();
            // FOR UPDATE over the whole table: two PCs cannot add the same person at the same moment.
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT id,student_no,full_name,course_year,email FROM borrowers FOR UPDATE");
                    ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    if (rs.getInt(1) != id) { others.add(new Object[]{rs.getString(2), rs.getString(3)}); continue; }
                    was = new String[]{rs.getString(3), rs.getString(2), rs.getString(4), rs.getString(5)};
                    // Doubles saved before this rule stay editable: only a changed name or ID is checked.
                    if (dupKey(was[1]).equals(noKey)) noKey = "";
                    if (dupKey(was[0]).equals(nameKey)) nameKey = "";
                }
            }
            if (id >= 0 && was == null) throw new IllegalArgumentException("This borrower no longer exists.");
            for (Object[] o : others) {
                if (!noKey.isEmpty() && noKey.equals(dupKey(o[0])))
                    throw new IllegalArgumentException("Student ID " + no + " already belongs to " + o[1] + ".");
                if (!nameKey.isEmpty() && nameKey.equals(dupKey(o[1])))
                    throw new IllegalArgumentException(o[1] + " is already in the borrowers list"
                            + (dupKey(o[0]).isEmpty() ? "." : " (Student ID " + o[0] + ")."));
            }
            if (id < 0) exec(c, "INSERT INTO borrowers(student_no,full_name,course_year,email) VALUES(?,?,?,?)", no, name, ys, email);
            else exec(c, "UPDATE borrowers SET student_no=?,full_name=?,course_year=?,email=? WHERE id=?", no, name, ys, email, id);
            audit(c, attempt.changed(was == null ? "" : describe(BORROWER, was, now), describe(BORROWER, now, was)), true);
            return null;
        });
    }
    private static final String[] BORROWER = {"Name", "Student ID", "Yr & Section", "Email"};
    /** Labelled fields as text; with something to compare to, only the fields that differ. */
    private static String describe(String[] labels, String[] v, String[] other) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < v.length; i++) {
            String x = v[i] == null ? "" : v[i];
            if (other == null || !x.equals(other[i] == null ? "" : other[i])) out.add(labels[i] + ": " + (x.isBlank() ? "none" : x));
        }
        return String.join("; ", out);
    }
    public static boolean hasLoans(int borrowerId) {
        return !rows("SELECT id FROM loans WHERE borrower_id=? LIMIT 1", borrowerId).isEmpty();
    }
    public static void deleteBorrower(int id, String reason) {
        adminOnly();
        List<Object[]> r = rows("SELECT full_name,student_no,course_year,email FROM borrowers WHERE id=?", id);
        if (r.isEmpty()) return;
        String[] was = Arrays.stream(r.get(0)).map(v -> v == null ? "" : v.toString()).toArray(String[]::new);
        Entry e = new Entry(actor, "DELETE BORROWER", "Borrower #" + id, was[0]).changed(describe(BORROWER, was, null), "").because(reason);
        tx(e, c -> {
            if (exec(c, "DELETE FROM borrowers WHERE id=? AND NOT EXISTS (SELECT 1 FROM loans WHERE borrower_id=?)", id, id) == 0)
                throw new IllegalArgumentException("Cannot delete: this borrower has loan records.");
            audit(c, e, true);
            return null;
        });
    }

    // ---- fund sources ----
    /** id, name, description, total fund, lent out, collected, available */
    public static List<Object[]> funds() {
        return rows("SELECT id,name,description,total_amount,lent,collected," +
                "(total_amount-lent+collected-event_expenses) AS available FROM (" +
                "SELECT f.id,f.name,f.description,f.total_amount," +
                "IFNULL((SELECT SUM(l.amount) FROM loans l WHERE l.fund_id=f.id),0) AS lent," +
                "IFNULL((SELECT SUM(p.amount) FROM payments p JOIN loans l ON l.id=p.loan_id WHERE l.fund_id=f.id AND p.verified),0) AS collected," +
                "IFNULL((SELECT SUM(a.amount) FROM fund_expense_allocations a WHERE a.fund_id=f.id),0) AS event_expenses " +
                "FROM fund_sources f) t ORDER BY id DESC");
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
                "+ IFNULL((SELECT SUM(p.amount) FROM payments p JOIN loans l ON l.id=p.loan_id WHERE l.fund_id=f.id AND p.verified),0) " +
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
        audited(new Entry(actor, "ADD FUND SOURCE", "Fund source #", name + ", " + Theme.php(amount)).changed("", "Amount: " + Theme.php(amount)),
                "INSERT INTO fund_sources(name,description,total_amount) VALUES(?,?,?)", name, desc, amount);
    }
    public static void addToFund(int id, double amount) {
        Entry e = new Entry(actor, "ADD FUNDS", "Fund source #" + id, Theme.php(amount) + " to " + fundName(id));
        tx(e, c -> {
            BigDecimal before = decimal(c, "SELECT total_amount FROM fund_sources WHERE id=? FOR UPDATE", id);
            exec(c, "UPDATE fund_sources SET total_amount=total_amount+? WHERE id=?", amount, id);
            BigDecimal after = decimal(c, "SELECT total_amount FROM fund_sources WHERE id=?", id);
            audit(c, e.changed("Amount: " + Theme.php(before), "Amount: " + Theme.php(after)), true);
            return null;
        });
    }
    public static void deleteFund(int id, String reason) {
        List<Object[]> r = rows("SELECT total_amount FROM fund_sources WHERE id=?", id);
        audited(new Entry(actor, "DELETE FUND SOURCE", "Fund source #" + id, fundName(id))
                        .changed(r.isEmpty() ? "" : "Amount: " + Theme.php(r.get(0)[0]), "").because(reason),
                "DELETE FROM fund_sources WHERE id=?", id);
    }
    /** Replaces a mistyped total. Refused if loans and expenses already use more than the new amount. */
    public static void correctFund(int id, double amount, String reason) {
        String name = fundName(id);
        Entry e = new Entry(actor, "CORRECT FUND AMOUNT", "Fund source #" + id, name + ", now " + Theme.php(amount)).because(reason);
        tx(e, c -> {
            Map<Integer, BigDecimal> funds = lockAllFundBalances(c);
            BigDecimal before = decimal(c, "SELECT total_amount FROM fund_sources WHERE id=?", id);
            if (before.compareTo(BigDecimal.valueOf(amount)) == 0) throw new IllegalArgumentException("Nothing was changed.");
            exec(c, "UPDATE fund_sources SET total_amount=? WHERE id=?", amount, id);
            checkFunds(c, funds);
            audit(c, new Entry(actor, e.action, e.record, e.details + " (was " + Theme.php(before) + ")")
                    .changed("Amount: " + Theme.php(before), "Amount: " + Theme.php(amount)).because(reason), true);
            return null;
        });
    }
    /** Refuses a correction that takes more from a fund than it has. before = balances from lockAllFundBalances. */
    private static void checkFunds(Connection c, Map<Integer, BigDecimal> before) throws SQLException {
        for (Map.Entry<Integer, BigDecimal> f : before.entrySet()) {
            BigDecimal now = available(c, f.getKey());
            if (now.signum() < 0 && now.compareTo(f.getValue()) < 0)
                throw new IllegalArgumentException("Insufficient funds: " + fundName(f.getKey()) + " would be short by " + Theme.php(now.negate()) + ".");
        }
    }
    private static BigDecimal decimal(Connection c, String sql, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new SQLException("This record no longer exists.");
                return rs.getBigDecimal(1);
            }
        }
    }
    private static String loanBalance(Connection c, int loanId) throws SQLException {
        return "Loan balance: " + Theme.php(decimal(c, "SELECT balance FROM v_loans WHERE id=?", loanId));
    }
    private static String fundName(int id) {
        List<Object[]> r = rows("SELECT name FROM fund_sources WHERE id=?", id);
        return r.isEmpty() ? "fund #" + id : r.get(0)[0].toString();
    }
    public static List<Object[]> fundExpenses() {
        return rows("SELECT e.id,e.event_name,e.description,e.amount,e.expense_date," +
                "IFNULL(a.allocations,'Pooled funds'),e.recorded_by,e.created_at " +
                "FROM fund_expenses e LEFT JOIN (" +
                "SELECT x.expense_id,GROUP_CONCAT(CONCAT(f.name,': PHP ',FORMAT(x.amount,2)) ORDER BY f.id SEPARATOR '; ') AS allocations " +
                "FROM fund_expense_allocations x JOIN fund_sources f ON f.id=x.fund_id GROUP BY x.expense_id" +
                ") a ON a.expense_id=e.id ORDER BY e.id DESC");
    }
    public static void recordFundExpense(String eventName, String description, double amount,
            java.sql.Date expenseDate, String recordedBy) {
        if (amount <= 0) throw new IllegalArgumentException("Expense amount must be greater than 0.");
        if (eventName == null || eventName.isBlank()) throw new IllegalArgumentException("Event name is required.");
        if (expenseDate == null) throw new IllegalArgumentException("Expense date is required.");
        Entry entry = new Entry(recordedBy, "EVENT EXPENSE", "Event expense #",
                eventName.trim() + ", " + Theme.php(amount) + ", dated " + expenseDate);
        tx(entry, c -> {
            Map<Integer, BigDecimal> balances = lockAllFundBalances(c);
            BigDecimal available = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal remaining = BigDecimal.valueOf(amount);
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
            allocate(c, expenseId, remaining, balances);
            BigDecimal left = available.subtract(BigDecimal.valueOf(amount));
            audit(c, new Entry(recordedBy, entry.action, entry.record + expenseId, entry.details)
                    .changed("Available funds: " + Theme.php(available), "Available funds: " + Theme.php(left)), true);
            return null;
        });
    }

    /** Splits an expense over the funds in ID order. balances = what each fund has without this expense. */
    private static void allocate(Connection c, int expenseId, BigDecimal remaining, Map<Integer, BigDecimal> balances) throws SQLException {
        BigDecimal available = balances.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        if (remaining.compareTo(available) > 0) {
            throw new IllegalArgumentException("Insufficient funds. Available: PHP "
                    + String.format(java.util.Locale.US, "%,.2f", available.doubleValue()));
        }
        for (Map.Entry<Integer, BigDecimal> fund : balances.entrySet()) {
            if (remaining.signum() == 0) break;
            BigDecimal allocation = fund.getValue().max(BigDecimal.ZERO).min(remaining);
            if (allocation.signum() == 0) continue;
            exec(c, "INSERT INTO fund_expense_allocations(expense_id,fund_id,amount) VALUES(?,?,?)", expenseId, fund.getKey(), allocation);
            remaining = remaining.subtract(allocation);
        }
        if (remaining.signum() > 0) throw new SQLException("Could not allocate the full event expense.");
    }
    private static final String[] EXPENSE = {"Event", "Description", "Amount", "Date"};
    /** The expense's fields as text, locked for a change. */
    private static String[] lockExpense(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT event_name,description,amount,expense_date FROM fund_expenses WHERE id=? FOR UPDATE")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("This event expense no longer exists.");
                return new String[]{rs.getString(1), rs.getString(2), Theme.php(rs.getBigDecimal(3)), rs.getString(4)};
            }
        }
    }
    public static void updateFundExpense(int id, String eventName, String description, double amount, java.sql.Date expenseDate, String reason) {
        if (eventName == null || eventName.isBlank()) throw new IllegalArgumentException("Event name is required.");
        Entry e = new Entry(actor, "EDIT EVENT EXPENSE", "Event expense #" + id, eventName + ", now " + Theme.php(amount)).because(reason);
        tx(e, c -> {
            lockAllFundBalances(c);
            String[] was = lockExpense(c, id), now = {eventName, description, Theme.php(amount), expenseDate.toString()};
            String before = describe(EXPENSE, was, now);
            if (before.isEmpty()) throw new IllegalArgumentException("Nothing was changed.");
            exec(c, "UPDATE fund_expenses SET event_name=?,description=?,amount=?,expense_date=? WHERE id=?",
                    eventName, description.isBlank() ? null : description, amount, expenseDate, id);
            if (!was[2].equals(now[2])) {
                exec(c, "DELETE FROM fund_expense_allocations WHERE expense_id=?", id);
                allocate(c, id, BigDecimal.valueOf(amount), lockAllFundBalances(c));
            }
            audit(c, new Entry(actor, e.action, e.record, e.details + " (was " + was[2] + ")")
                    .changed(before, describe(EXPENSE, now, was)).because(reason), true);
            return null;
        });
    }
    /** The money goes back to the funds it came from. */
    public static void deleteFundExpense(int id, String reason) {
        Entry e = new Entry(actor, "DELETE EVENT EXPENSE", "Event expense #" + id, "").because(reason);
        tx(e, c -> {
            lockAllFundBalances(c);
            String[] was = lockExpense(c, id);
            exec(c, "DELETE FROM fund_expenses WHERE id=?", id);
            audit(c, new Entry(actor, e.action, e.record, was[0] + ", " + was[2]).changed(describe(EXPENSE, was, null), "").because(reason), true);
            return null;
        });
    }

    // ---- loans ----
    // Loans saved before times were recorded show only their date.
    private static final String LOANS = "SELECT v.id,DATE_FORMAT(IFNULL(l.created_at,l.date_lent),IF(l.created_at IS NULL,'%Y-%m-%d','%Y-%m-%d %H:%i'))," +
            "v.full_name,v.fund_name,v.principal,v.interest,v.total,v.paid,v.pending,v.balance,v.due_date,v.next_interest_date,v.status " +
            "FROM v_loans v JOIN loans l ON l.id=v.id ";
    public static List<Object[]> loans() {
        return rows(LOANS + "ORDER BY v.id DESC");
    }
    public static List<Object[]> loansFor(int borrowerId) {
        return rows(LOANS + "WHERE v.borrower_id=? ORDER BY v.id DESC", borrowerId);
    }
    public static void addLoan(int borrowerId, int fundId, double amount, String due, String purpose) {
        adminOnly();
        Entry entry = loanEntry("NEW LOAN", "Loan #", borrowerId, fundId, amount, due, purpose);
        tx(entry, c -> {
            insertLoan(c, entry, borrowerId, fundId, amount, due, purpose, null);
            return null;
        });
    }
    private static Entry loanEntry(String action, String record, int borrowerId, int fundId, double amount, String due, String purpose) {
        List<Object[]> b = rows("SELECT full_name FROM borrowers WHERE id=?", borrowerId);
        String borrower = b.isEmpty() ? "borrower #" + borrowerId : b.get(0)[0].toString(), fund = fundName(fundId);
        return new Entry(actor, action, record, borrower + ", " + Theme.php(amount) + " from " + fund + ", due " + due)
                .changed("", "Principal: " + Theme.php(amount) + "; Monthly rate: " + MONTHLY_RATE + "%; Due: " + due
                        + (purpose == null || purpose.isBlank() ? "" : "; Purpose: " + purpose));
    }
    /** lentAt = when the money was handed over; null means now. */
    private static void insertLoan(Connection c, Entry entry, int borrowerId, int fundId, double amount, String due, String purpose,
            String lentAt) throws SQLException {
        BigDecimal available = lockAndGetAvailable(c, fundId);
        if (BigDecimal.valueOf(amount).compareTo(available) > 0) {
            throw new IllegalArgumentException("Insufficient funds. Available: PHP "
                    + String.format(java.util.Locale.US, "%,.2f", available.doubleValue()));
        }
        exec(c, "INSERT INTO loans(borrower_id,fund_id,amount,monthly_rate,date_lent,due_date,next_interest_date,purpose,created_at) " +
                "VALUES(?,?,?,?,DATE(IFNULL(?,NOW())),?,DATE_ADD(DATE(IFNULL(?,NOW())),INTERVAL 1 MONTH),?,IFNULL(?,NOW()))",
                borrowerId, fundId, amount, MONTHLY_RATE, lentAt, java.sql.Date.valueOf(due), lentAt, purpose, lentAt);
        audit(c, entry, true);
    }
    private static final String[] LOAN = {"Borrower", "Fund source", "Principal", "Due", "Purpose"};
    /** borrower id, fund id, amount, due date, purpose, date lent */
    public static Object[] loan(int id) {
        List<Object[]> r = rows("SELECT borrower_id,fund_id,amount,due_date,purpose,date_lent FROM loans WHERE id=?", id);
        if (r.isEmpty()) throw new IllegalArgumentException("This loan no longer exists.");
        return r.get(0);
    }
    /** The loan's fields as text, locked for a change, plus its date lent. */
    private static String[] lockLoan(Connection c, int id) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT b.full_name,f.name,l.amount,l.due_date,l.purpose,l.date_lent FROM loans l " +
                "JOIN borrowers b ON b.id=l.borrower_id JOIN fund_sources f ON f.id=l.fund_id WHERE l.id=? FOR UPDATE")) {
            ps.setInt(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) throw new IllegalArgumentException("This loan no longer exists.");
                return new String[]{rs.getString(1), rs.getString(2), Theme.php(rs.getBigDecimal(3)), rs.getString(4), rs.getString(5), rs.getString(6)};
            }
        }
    }
    /** Corrects a mistyped loan. A new amount also recalculates the interest already charged on it. */
    public static void updateLoan(int id, int borrowerId, int fundId, double amount, String due, String purpose, String reason) {
        adminOnly();
        List<Object[]> b = rows("SELECT full_name FROM borrowers WHERE id=?", borrowerId);
        if (b.isEmpty()) throw new IllegalArgumentException("This borrower no longer exists.");
        String borrower = b.get(0)[0].toString(), fund = fundName(fundId);
        Entry e = new Entry(actor, "EDIT LOAN", "Loan #" + id, borrower + ", now " + Theme.php(amount)).because(reason);
        tx(e, c -> {
            String[] was = lockLoan(c, id);
            Map<Integer, BigDecimal> funds = lockAllFundBalances(c);
            String lent = was[5];
            was = Arrays.copyOf(was, LOAN.length);
            String[] now = {borrower, fund, Theme.php(amount), due, purpose};
            String before = describe(LOAN, was, now);
            if (before.isEmpty()) throw new IllegalArgumentException("Nothing was changed.");
            if (due.compareTo(lent) < 0) throw new IllegalArgumentException("The due date is before the date lent (" + lent + ").");
            before += "; " + loanBalance(c, id);
            BigDecimal more = BigDecimal.valueOf(amount).subtract(decimal(c, "SELECT amount FROM loans WHERE id=?", id));
            exec(c, "UPDATE loans SET borrower_id=?,fund_id=?,amount=?,due_date=?,purpose=? WHERE id=?",
                    borrowerId, fundId, amount, java.sql.Date.valueOf(due), purpose, id);
            if (more.signum() != 0) recalculateInterest(c, id, more);
            if (decimal(c, "SELECT balance-pending FROM v_loans WHERE id=?", id).signum() < 0)
                throw new IllegalArgumentException("The payments already recorded are more than the corrected loan.");
            checkFunds(c, funds);
            audit(c, new Entry(actor, e.action, e.record, e.details + " (was " + was[2] + ")")
                    .changed(before, describe(LOAN, now, was) + "; " + loanBalance(c, id)).because(reason), true);
            return null;
        });
    }
    /** more = how much the principal rose (or fell, if negative). Each month's charge is redone on the balance it should have had. */
    private static void recalculateInterest(Connection c, int loanId, BigDecimal more) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT id,balance_before,rate,amount FROM interest_charges WHERE loan_id=? ORDER BY id FOR UPDATE")) {
            ps.setInt(1, loanId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal balance = rs.getBigDecimal(2).add(more).max(BigDecimal.ZERO);
                    BigDecimal charge = balance.multiply(rs.getBigDecimal(3)).divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
                    exec(c, "UPDATE interest_charges SET balance_before=?,amount=? WHERE id=?", balance, charge, rs.getInt(1));
                    more = more.add(charge).subtract(rs.getBigDecimal(4));
                }
            }
        }
    }
    /** Refused while the loan has payments, so no received money disappears with it. */
    public static void deleteLoan(int id, String reason) {
        adminOnly();
        Entry e = new Entry(actor, "DELETE LOAN", "Loan #" + id, "").because(reason);
        tx(e, c -> {
            String[] was = Arrays.copyOf(lockLoan(c, id), LOAN.length);
            if (decimal(c, "SELECT COUNT(*) FROM payments WHERE loan_id=?", id).signum() > 0)
                throw new IllegalArgumentException("Cannot delete: this loan has payments. Edit the loan instead, or delete its payments first.");
            String before = describe(LOAN, was, null) + "; " + loanBalance(c, id);
            exec(c, "DELETE FROM loans WHERE id=?", id);
            audit(c, new Entry(actor, e.action, e.record, was[0] + ", " + was[2]).changed(before, "").because(reason), true);
            return null;
        });
    }
    /** name, email, balance, due_date, status, payments waiting to be verified */
    public static List<Object[]> loanInfo(int id) {
        return rows("SELECT full_name,email,balance,due_date,status,pending FROM v_loans WHERE id=?", id);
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
        Entry entry = new Entry(SYSTEM, "MONTHLY INTEREST", "Loan #" + loanId, Theme.php(amount) + " on " + loanLabel(loanId) + ", for " + expected)
                .changed("Loan balance: " + Theme.php(before), "Loan balance: " + Theme.php(before + amount));
        return tx(entry, c -> {
            if (exec(c, "UPDATE loans SET next_interest_date=DATE_ADD(next_interest_date,INTERVAL 1 MONTH) WHERE id=? AND next_interest_date=?",
                    loanId, expected) != 1) return false;
            exec(c, "INSERT INTO interest_charges(loan_id,amount,rate,balance_before,applied_on) VALUES(?,?,?,?,?)",
                    loanId, amount, rate, before, expected);
            audit(c, entry, true);
            return true;
        });
    }
    public static List<Object[]> interestLog() {
        return rows("SELECT c.id,b.full_name,c.applied_on,c.balance_before,c.rate,c.amount,DATE_FORMAT(c.created_at,'%Y-%m-%d %H:%i') FROM interest_charges c " +
                    "JOIN loans l ON l.id=c.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY c.id DESC");
    }

    // ---- payments ----
    public static List<Object[]> payments() {
        return rows("SELECT p.id,b.full_name,p.amount,p.method,p.reference,IF(p.verified,'YES','NO'),p.recorded_by,p.paid_at FROM payments p " +
                    "JOIN loans l ON l.id=p.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY p.id DESC");
    }
    public static void addPayment(int loanId, double amt, String method, String ref, boolean verified, String by) {
        adminOnly();
        Entry entry = new Entry(by, "RECORD PAYMENT", "Payment #", paymentText(loanId, amt, method, ref) + (verified ? "" : ", not verified"));
        tx(entry, c -> {
            insertPayment(c, entry, loanId, amt, method, ref, verified, by, null);
            return null;
        });
    }
    private static String paymentText(int loanId, double amt, String method, String ref) {
        return Theme.php(amt) + " " + method + (ref.isBlank() ? "" : " ref " + ref) + " for " + loanLabel(loanId);
    }
    /** paidAt = when the money was received; null means now. */
    private static void insertPayment(Connection c, Entry entry, int loanId, double amt, String method, String ref, boolean verified,
            String by, String paidAt) throws SQLException {
        BigDecimal balance = checkPayment(c, loanId, amt, BigDecimal.ZERO);
        exec(c, "INSERT INTO payments(loan_id,amount,method,reference,verified,recorded_by,paid_at) VALUES(?,?,?,?,?,?,IFNULL(?,NOW()))",
                loanId, amt, method, ref, verified, by, paidAt);
        audit(c, entry.changed("Loan balance: " + Theme.php(balance), loanBalance(c, loanId)), true);
    }
    /** Refuses more than the loan still needs. waiting = other money already received but not counted. Returns the balance. */
    private static BigDecimal checkPayment(Connection c, int loanId, double amt, BigDecimal waiting) throws SQLException {
        decimal(c, "SELECT amount FROM loans WHERE id=? FOR UPDATE", loanId);   // one payment per loan at a time, across PCs
        BigDecimal balance = decimal(c, "SELECT balance FROM v_loans WHERE id=?", loanId);
        BigDecimal pending = decimal(c, "SELECT pending FROM v_loans WHERE id=?", loanId).add(waiting);
        if (BigDecimal.valueOf(amt).compareTo(balance.subtract(pending)) > 0)
            throw new IllegalArgumentException("The amount exceeds the balance (" + Theme.php(balance)
                    + (pending.signum() > 0 ? ", with " + Theme.php(pending) + " in payments waiting to be verified" : "") + ").");
        return balance;
    }
    /** From here on the payment counts: the loan balance goes down and the money is available again. */
    public static void verifyPayment(int id) {
        adminOnly();
        Entry e = new Entry(actor, "VERIFY PAYMENT", "Payment #" + id, "");
        tx(e, c -> {
            int loanId;
            BigDecimal amount;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT l.id,p.amount,p.verified FROM payments p JOIN loans l ON l.id=p.loan_id WHERE p.id=? FOR UPDATE")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("This payment no longer exists.");
                    if (rs.getBoolean(3)) throw new IllegalArgumentException("This payment is already verified.");
                    loanId = rs.getInt(1);
                    amount = rs.getBigDecimal(2);
                }
            }
            String before = "Verified: No; " + loanBalance(c, loanId);
            exec(c, "UPDATE payments SET verified=1,paid_at=paid_at WHERE id=?", id);
            audit(c, new Entry(actor, e.action, e.record, Theme.php(amount) + " for " + loanLabel(loanId))
                    .changed(before, "Verified: Yes; " + loanBalance(c, loanId)), true);
            return null;
        });
    }
    public static void deletePayment(int id, String reason) {
        adminOnly();
        Entry entry = new Entry(actor, "DELETE PAYMENT", "Payment #" + id, "").because(reason);
        tx(entry, c -> {
            int fundId, loanId;
            try (PreparedStatement ps = c.prepareStatement(
                    "SELECT l.fund_id,l.id FROM payments p JOIN loans l ON l.id=p.loan_id WHERE p.id=? FOR UPDATE")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    fundId = rs.getInt(1);
                    loanId = rs.getInt(2);
                }
            }

            BigDecimal available = lockAndGetAvailable(c, fundId);
            BigDecimal paymentAmount;
            boolean verified;
            try (PreparedStatement ps = c.prepareStatement("SELECT amount,verified FROM payments WHERE id=?")) {
                ps.setInt(1, id);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        return null;
                    }
                    paymentAmount = rs.getBigDecimal(1);
                    verified = rs.getBoolean(2);
                }
            }
            if (verified && available.subtract(paymentAmount).signum() < 0) {   // unverified money was never available
                throw new IllegalArgumentException(
                        "Cannot delete this payment because the funds have already been lent or spent.");
            }
            String before = loanBalance(c, loanId);
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM payments WHERE id=?")) {
                ps.setInt(1, id);
                ps.executeUpdate();
            }
            audit(c, new Entry(actor, entry.action, entry.record, Theme.php(paymentAmount) + " from " + loanLabel(loanId))
                    .changed(before, loanBalance(c, loanId)).because(reason), true);
            return null;
        });
    }

    // ---- staff requests: loans and payments that count only once the admin approves them ----
    /** id, submitted, status, type, amount, submitted by, details, decided by, decided at, reason. Staff see only their own. */
    // shortcut: loads only the newest 2000 (waiting ones first), page through the table if older ones are needed
    public static List<Object[]> requests() {
        return rows("SELECT r.id,r.submitted_at,r.status,IF(r.type='LOAN','Loan','Payment'),r.amount,IFNULL(CONCAT(u.full_name,' (',u.username,')'),r.submitted_by)," +
                "r.details,r.decided_by,r.decided_at,r.reason FROM approval_requests r LEFT JOIN users u ON u.username=r.submitted_by " +
                "WHERE ? OR r.submitted_by=? ORDER BY r.status='PENDING' DESC,r.id DESC LIMIT 2000", admin, actor);
    }
    /** The receipt photo (JPEG). Opening one is logged, because it shows borrower data. */
    public static byte[] receipt(int id) {
        List<Object[]> r = rows("SELECT receipt FROM approval_requests WHERE id=? AND (? OR submitted_by=?)", id, admin, actor);
        if (r.isEmpty()) throw new IllegalArgumentException("This request no longer exists.");
        log("VIEW", "Request #" + id, "Opened the receipt");
        return (byte[]) r.get(0)[0];
    }
    private static void needReceipt(byte[] receipt) {
        if (receipt == null || receipt.length == 0) throw new IllegalArgumentException("A photo of the receipt is required.");
    }
    public static void submitLoan(int borrowerId, int fundId, double amount, String due, String purpose, byte[] receipt) {
        needReceipt(receipt);
        Entry e = loanEntry("SUBMIT LOAN", "Request #", borrowerId, fundId, amount, due, purpose);
        tx(e, c -> {
            BigDecimal available = lockAndGetAvailable(c, fundId);
            BigDecimal waiting = decimal(c, "SELECT IFNULL(SUM(amount),0) FROM approval_requests WHERE type='LOAN' AND status='PENDING' AND fund_id=?", fundId);
            if (BigDecimal.valueOf(amount).compareTo(available.subtract(waiting)) > 0)
                throw new IllegalArgumentException("Insufficient funds. Available: " + Theme.php(available)
                        + (waiting.signum() > 0 ? ", with " + Theme.php(waiting) + " in loans waiting for approval" : "") + ".");
            exec(c, "INSERT INTO approval_requests(type,borrower_id,fund_id,amount,due_date,purpose,details,receipt,submitted_by) VALUES('LOAN',?,?,?,?,?,?,?,?)",
                    borrowerId, fundId, amount, java.sql.Date.valueOf(due), purpose, cut(e.details, 500), receipt, actor);
            audit(c, e, true);
            return null;
        });
    }
    public static void submitPayment(int loanId, double amt, String method, String ref, byte[] receipt) {
        needReceipt(receipt);
        Entry e = new Entry(actor, "SUBMIT PAYMENT", "Request #", paymentText(loanId, amt, method, ref));
        tx(e, c -> {
            decimal(c, "SELECT amount FROM loans WHERE id=? FOR UPDATE", loanId);
            checkPayment(c, loanId, amt, decimal(c, "SELECT IFNULL(SUM(amount),0) FROM approval_requests WHERE type='PAYMENT' AND status='PENDING' AND loan_id=?", loanId));
            exec(c, "INSERT INTO approval_requests(type,loan_id,amount,method,reference,details,receipt,submitted_by) VALUES('PAYMENT',?,?,?,?,?,?,?)",
                    loanId, amt, method, ref, cut(e.details, 500), receipt, actor);
            audit(c, e, true);
            return null;
        });
    }
    /** Releases the loan or counts the payment, dated when the staff member submitted it. */
    public static void approveRequest(int id) { decide(id, true, ""); }
    public static void rejectRequest(int id, String reason) {
        if (reason == null || reason.isBlank()) throw new IllegalArgumentException("A reason is required.");
        decide(id, false, reason);
    }
    private static void decide(int id, boolean approve, String reason) {
        adminOnly();
        Entry e = new Entry(actor, approve ? "APPROVE REQUEST" : "REJECT REQUEST", "Request #" + id, "").because(reason);
        tx(e, c -> {
            String details;
            try (PreparedStatement ps = c.prepareStatement("SELECT type,borrower_id,fund_id,loan_id,amount,due_date,purpose,method,reference," +
                    "details,status,submitted_by,DATE_FORMAT(submitted_at,'%Y-%m-%d %H:%i:%s') FROM approval_requests WHERE id=? FOR UPDATE")) {
                ps.setInt(1, id);
                try (ResultSet r = ps.executeQuery()) {
                    if (!r.next()) throw new IllegalArgumentException("This request no longer exists.");
                    if (!"PENDING".equals(r.getString(11)))
                        throw new IllegalArgumentException("This request was already " + r.getString(11).toLowerCase(Locale.ROOT) + ".");
                    details = r.getString(10) + ", submitted by " + r.getString(12);
                    String by = r.getString(12), at = r.getString(13), from = ", submitted by " + by + " (request #" + id + ")";
                    double amount = r.getDouble(5);
                    if (approve && "LOAN".equals(r.getString(1))) {
                        int borrower = r.getInt(2), fund = r.getInt(3);
                        if (borrower == 0 || fund == 0) throw new IllegalArgumentException("The borrower or fund source was deleted, so this can only be rejected.");
                        Entry l = loanEntry("NEW LOAN", "Loan #", borrower, fund, amount, r.getString(6), r.getString(7));
                        insertLoan(c, new Entry(actor, l.action, l.record, l.details + from).changed("", l.after),
                                borrower, fund, amount, r.getString(6), r.getString(7), at);
                    } else if (approve) {
                        int loan = r.getInt(4);
                        if (loan == 0) throw new IllegalArgumentException("The loan was deleted, so this can only be rejected.");
                        insertPayment(c, new Entry(actor, "RECORD PAYMENT", "Payment #", paymentText(loan, amount, r.getString(8), r.getString(9)) + from),
                                loan, amount, r.getString(8), r.getString(9), true, by, at);
                    }
                }
            }
            exec(c, "UPDATE approval_requests SET status=?,decided_by=?,decided_at=NOW(),reason=? WHERE id=?",
                    approve ? "APPROVED" : "REJECTED", actor, cut(reason, 255), id);
            audit(c, new Entry(actor, e.action, e.record, details)
                    .changed("Status: Pending", "Status: " + (approve ? "Approved" : "Rejected")).because(reason), true);
            return null;
        });
    }

    // ---- staff accounts ----
    /** name = the person's name or position, such as Vice President. */
    public static void addStaff(String username, String name, String password) {
        adminOnly();
        if (!username.matches("\\S{3,50}")) throw new IllegalArgumentException("The username must be 3 to 50 characters without spaces.");
        if (name.isBlank() || name.length() > 100) throw new IllegalArgumentException("Enter a name or position of up to 100 characters.");
        if (password.length() < 8) throw new IllegalArgumentException("Password must be at least 8 characters.");
        if (!rows("SELECT id FROM users WHERE username=?", username).isEmpty()) throw new IllegalArgumentException("The username " + username + " is already taken.");
        audited(new Entry(actor, "ADD STAFF LOGIN", "User #", name + " (" + username + ")").changed("", "Role: STAFF"),
                "INSERT INTO users(username,password_hash,full_name,role) VALUES(?,?,?,'STAFF')", username, hash(password), name);
    }

    // ---- notifications / stats ----
    public static void logNotif(int loanId, String type, String channel, String status) {
        exec("INSERT INTO notifications(loan_id,type,channel,status) VALUES(?,?,?,?)", loanId, type, channel, status);
        Entry e = new Entry(type.equals("MANUAL") ? actor : SYSTEM, "SEND NOTICE", "Loan #" + loanId, type + " by " + channel + " for " + loanLabel(loanId));
        try (Connection c = Db.get()) { audit(c, e, status.equals("SENT")); }
        catch (SQLException ex) { throw new RuntimeException(ex.getMessage(), ex); }
    }
    public static List<Object[]> notifications() {
        return rows("SELECT n.id,b.full_name,n.type,n.channel,n.status,n.sent_at FROM notifications n " +
                    "JOIN loans l ON l.id=n.loan_id JOIN borrowers b ON b.id=l.borrower_id ORDER BY n.id DESC LIMIT 300");
    }
    /** total fund, lent out, collected, outstanding, overdue, event expenses */
    public static Object[] stats() {
        return rows("SELECT (SELECT IFNULL(SUM(total_amount),0) FROM fund_sources)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM loans)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM payments WHERE verified)," +
                    "IFNULL(SUM(CASE WHEN balance>0 THEN balance ELSE 0 END),0)," +
                    "IFNULL(SUM(CASE WHEN status='OVERDUE' THEN balance ELSE 0 END),0)," +
                    "(SELECT IFNULL(SUM(amount),0) FROM fund_expenses) FROM v_loans").get(0);
    }
}
