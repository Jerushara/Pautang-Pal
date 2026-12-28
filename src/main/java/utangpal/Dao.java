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
    private static void audit(Connection c, String user, String action, String details) throws SQLException {
        String d = details.length() > 500 ? details.substring(0, 500) : details;
        exec(c, "INSERT INTO audit_log(username,action,details) VALUES(?,?,?)", user, action, d);
    }
    /** Runs one change and its audit entry together, so neither is saved without the other. */
    private static int audited(String user, String action, String details, String sql, Object... a) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int n = exec(c, sql, a);
                if (n > 0) audit(c, user, action, details);
                c.commit();
                return n;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }
    public static void logout() {
        try (Connection c = Db.get()) { audit(c, actor, "LOG OUT", ""); }
        catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }
    // shortcut: loads and searches only the newest 2000 entries, page through the table if older ones are needed
    public static List<Object[]> auditLog() {
        return rows("SELECT id,created_at,username,action,details FROM audit_log ORDER BY id DESC LIMIT 2000");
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
                "WHEN 'RECORD PAYMENT' THEN 'Payment' WHEN 'DELETE PAYMENT' THEN 'Payment deleted' ELSE 'Event expense' END," +
                "NULL AS amount,username,details FROM audit_log WHERE action IN " +
                "('ADD FUND SOURCE','ADD FUNDS','DELETE FUND SOURCE','NEW LOAN','RECORD PAYMENT','DELETE PAYMENT','EVENT EXPENSE') " +
                "UNION ALL SELECT 0,DATE_FORMAT(p.paid_at," + at + "),'Payment',p.amount,p.recorded_by," +
                "CONCAT(p.method,IF(IFNULL(p.reference,'')='','',CONCAT(' ref ',p.reference)),' for loan #',l.id,' of ',b.full_name,IF(p.verified,'',', not verified')) " +
                "FROM payments p JOIN loans l ON l.id=p.loan_id JOIN borrowers b ON b.id=l.borrower_id WHERE p.paid_at<" + since +
                " UNION ALL SELECT 0,IF(l.created_at IS NULL,DATE_FORMAT(l.date_lent,'%Y-%m-%d'),DATE_FORMAT(l.created_at," + at + "))," +
                "'Loan released',l.amount,NULL,CONCAT(b.full_name,' from ',f.name,', due ',l.due_date) " +
                "FROM loans l JOIN borrowers b ON b.id=l.borrower_id JOIN fund_sources f ON f.id=l.fund_id " +
                "WHERE l.created_at IS NULL OR l.created_at<" + since +
                " UNION ALL SELECT 0,DATE_FORMAT(e.created_at," + at + "),'Event expense',e.amount,e.recorded_by," +
                "CONCAT(e.event_name,', dated ',e.expense_date) FROM fund_expenses e WHERE e.created_at<" + since +
                // An old fund's total also holds money added later, which has its own entry above.
                " UNION ALL SELECT 0,DATE_FORMAT(f.created_at," + at + "),'Fund source added',f.total_amount-IFNULL((" +
                "SELECT SUM(CAST(REPLACE(SUBSTRING_INDEX(SUBSTRING(a.details,5),' ',1),',','') AS DECIMAL(12,2))) FROM audit_log a " +
                "WHERE a.action='ADD FUNDS' AND SUBSTRING(a.details,LOCATE(' to ',a.details)+4)=f.name),0),NULL,f.name " +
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
                boolean isTreasurer;
                Timestamp lockedUntil;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT id,password_hash,login_failed_attempts,login_locked_until,username,role " +
                        "FROM users WHERE username=? FOR UPDATE")) {
                    ps.setString(1, username);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.commit();
                            return new LoginResult(LoginStatus.INVALID_CREDENTIALS, 0);
                        }
                        userId = rs.getInt(1);
                        storedHash = rs.getString(2);
                        failedAttempts = rs.getInt(3);
                        lockedUntil = rs.getTimestamp(4);
                        storedName = rs.getString(5);
                        isTreasurer = "TREASURER".equals(rs.getString(6));
                    }
                }

                LocalDateTime now = LocalDateTime.now();
                if (lockedUntil != null && lockedUntil.toLocalDateTime().isAfter(now)) {
                    int secondsLeft = (int) Math.max(1,
                            (lockedUntil.getTime() - System.currentTimeMillis() + 999) / 1000);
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
                    audit(c, storedName, "LOG IN", "");
                    c.commit();
                    actor = storedName;
                    treasurer = isTreasurer;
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
                audit(c, storedName, "FAILED LOG IN", nextLock != null ? "Account locked for " + LOGIN_LOCK_MINUTES + " minutes" : "");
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
        return audited(u, "CHANGE PASSWORD", "", "UPDATE users SET password_hash=?,login_failed_attempts=0,login_locked_until=NULL " +
                "WHERE username=? AND password_hash=?", hash(newPass), u, hash(oldPass)) == 1;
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
                audit(c, username, "RESET PASSWORD", "By emailed code");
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
                        if (!rs.next()) throw new IllegalArgumentException("The current password is incorrect.");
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
                audit(c, username, "CHANGE RECOVERY SETTINGS", "");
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
                    c.commit();
                    return false;
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE users SET password_hash=? WHERE id=?")) {
                    ps.setString(1, hash(newPass));
                    ps.setInt(2, userId);
                    ps.executeUpdate();
                }
                clearRecoveryLock(c, userId);
                audit(c, username, "RESET PASSWORD", "By recovery questions");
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
        saveBorrower(-1, no, name, ys, email);
    }
    public static void updateBorrower(int id, String no, String name, String ys, String email) {
        saveBorrower(id, no, name, ys, email);
    }
    /** Ignores case, spaces and punctuation, so "2021-001" and "2021 001" count as the same. */
    static String dupKey(Object v) {
        return v == null ? "" : v.toString().toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }
    /** id < 0 adds. Refuses a name or student ID that another borrower already has. */
    private static void saveBorrower(int id, String no, String name, String ys, String email) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                String nameKey = dupKey(name), noKey = dupKey(no), before = "";
                List<Object[]> others = new ArrayList<>();
                // FOR UPDATE over the whole table: two PCs cannot add the same person at the same moment.
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT id,student_no,full_name,course_year,email FROM borrowers FOR UPDATE");
                        ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        if (rs.getInt(1) != id) { others.add(new Object[]{rs.getString(2), rs.getString(3)}); continue; }
                        before = describe(rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5));
                        // Doubles saved before this rule stay editable: only a changed name or ID is checked.
                        if (dupKey(rs.getString(2)).equals(noKey)) noKey = "";
                        if (dupKey(rs.getString(3)).equals(nameKey)) nameKey = "";
                    }
                }
                for (Object[] o : others) {
                    if (!noKey.isEmpty() && noKey.equals(dupKey(o[0])))
                        throw new IllegalArgumentException("Student ID " + no + " already belongs to " + o[1] + ".");
                    if (!nameKey.isEmpty() && nameKey.equals(dupKey(o[1])))
                        throw new IllegalArgumentException(o[1] + " is already in the borrowers list"
                                + (dupKey(o[0]).isEmpty() ? "." : " (Student ID " + o[0] + ")."));
                }
                String after = describe(no, name, ys, email);
                if (id < 0) {
                    exec(c, "INSERT INTO borrowers(student_no,full_name,course_year,email) VALUES(?,?,?,?)", no, name, ys, email);
                    audit(c, actor, "ADD BORROWER", after);
                } else if (exec(c, "UPDATE borrowers SET student_no=?,full_name=?,course_year=?,email=? WHERE id=?",
                        no, name, ys, email, id) > 0) {
                    audit(c, actor, "EDIT BORROWER", "From: " + before + " | To: " + after);
                }
                c.commit();
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
    }
    private static String describe(String no, String name, String ys, String email) {
        return name + ", ID " + (no == null || no.isBlank() ? "none" : no) + ", " + ys + ", "
                + (email == null || email.isBlank() ? "no email" : email);
    }
    public static boolean hasLoans(int borrowerId) {
        return !rows("SELECT id FROM loans WHERE borrower_id=? LIMIT 1", borrowerId).isEmpty();
    }
    public static void deleteBorrower(int id) {
        List<Object[]> r = rows("SELECT full_name,student_no FROM borrowers WHERE id=?", id);
        if (r.isEmpty()) return;
        audited(actor, "DELETE BORROWER", r.get(0)[0] + ", ID " + (dupKey(r.get(0)[1]).isEmpty() ? "none" : r.get(0)[1]),
                "DELETE FROM borrowers WHERE id=? AND NOT EXISTS (SELECT 1 FROM loans WHERE borrower_id=?)", id, id);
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
                "FROM fund_sources f) t ORDER BY id DESC");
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
        audited(actor, "ADD FUND SOURCE", name + ", " + Theme.php(amount),
                "INSERT INTO fund_sources(name,description,total_amount) VALUES(?,?,?)", name, desc, amount);
    }
    public static void addToFund(int id, double amount) {
        audited(actor, "ADD FUNDS", Theme.php(amount) + " to " + fundName(id),
                "UPDATE fund_sources SET total_amount=total_amount+? WHERE id=?", amount, id);
    }
    public static void deleteFund(int id) {
        audited(actor, "DELETE FUND SOURCE", fundName(id), "DELETE FROM fund_sources WHERE id=?", id);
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
                audit(c, recordedBy, "EVENT EXPENSE", eventName.trim() + ", " + Theme.php(amount) + ", dated " + expenseDate);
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
    // Loans saved before times were recorded show only their date.
    private static final String LOANS = "SELECT v.id,DATE_FORMAT(IFNULL(l.created_at,l.date_lent),IF(l.created_at IS NULL,'%Y-%m-%d','%Y-%m-%d %H:%i'))," +
            "v.full_name,v.fund_name,v.principal,v.interest,v.total,v.paid,v.balance,v.due_date,v.next_interest_date,v.status " +
            "FROM v_loans v JOIN loans l ON l.id=v.id ";
    public static List<Object[]> loans() {
        return rows(LOANS + "ORDER BY v.id DESC");
    }
    public static List<Object[]> loansFor(int borrowerId) {
        return rows(LOANS + "WHERE v.borrower_id=? ORDER BY v.id DESC", borrowerId);
    }
    public static void addLoan(int borrowerId, int fundId, double amount, String due, String purpose) {
        List<Object[]> b = rows("SELECT full_name FROM borrowers WHERE id=?", borrowerId);
        String borrower = b.isEmpty() ? "borrower #" + borrowerId : b.get(0)[0].toString(), fund = fundName(fundId);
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
                audit(c, actor, "NEW LOAN", borrower + ", " + Theme.php(amount) + " from " + fund + ", due " + due);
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
        String label = loanLabel(loanId);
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
                audit(c, "SYSTEM", "MONTHLY INTEREST", Theme.php(amount) + " on " + label + ", for " + expected);
                c.commit();
                return true;
            } catch (SQLException e) { c.rollback(); throw e; }
        } catch (SQLException e) { throw new RuntimeException(e.getMessage(), e); }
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
        audited(by, "RECORD PAYMENT", Theme.php(amt) + " " + method + (ref.isBlank() ? "" : " ref " + ref) + " for " + loanLabel(loanId) + (verified ? "" : ", not verified"),
                "INSERT INTO payments(loan_id,amount,method,reference,verified,recorded_by) VALUES(?,?,?,?,?,?)", loanId, amt, method, ref, verified, by);
    }
    public static void deletePayment(int id) {
        try (Connection c = Db.get()) {
            c.setAutoCommit(false);
            try {
                int fundId, loanId;
                try (PreparedStatement ps = c.prepareStatement(
                        "SELECT l.fund_id,l.id FROM payments p JOIN loans l ON l.id=p.loan_id WHERE p.id=? FOR UPDATE")) {
                    ps.setInt(1, id);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            c.commit();
                            return;
                        }
                        fundId = rs.getInt(1);
                        loanId = rs.getInt(2);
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
                audit(c, actor, "DELETE PAYMENT", Theme.php(paymentAmount) + " from " + loanLabel(loanId));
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
