package utangpal;

import java.security.SecureRandom;

/** "Forgot password": emails a 6-digit code (valid 10 minutes, 5 tries), then sets the new password. */
public class PasswordReset {
    private static final SecureRandom RNG = new SecureRandom();
    private static String user, code, sentTo = "";
    private static long expires, lastSent;
    private static int tries;

    /** Emails a fresh code to the account's email. Throws a readable error if it can't. */
    public static synchronized void start(String username) throws Exception {
        try { send(username); }
        catch (Exception e) { Dao.logAccount(username, "REQUEST PASSWORD RESET", "", e); throw e; }
        Dao.logAccount(username, "REQUEST PASSWORD RESET", "Code emailed", null);
    }
    private static void send(String username) throws Exception {
        long now = System.currentTimeMillis();
        if (now - lastSent < 30_000) throw new Exception("Please wait a few seconds before requesting another code.");
        String email = Dao.userEmail(username);
        if (email.isEmpty())
            throw new Exception("We couldn't send a code. Check the username, and make sure this account has an email address on file.");
        String c = String.format("%06d", RNG.nextInt(1_000_000));
        Notifier.email(email, "PautangPal - Password Reset Code",
                "Your PautangPal password reset code is: " + c + "\n\n"
                + "It expires in 10 minutes. If you did not request this, you can ignore this email.\n\n"
                + "PautangPal - JPCS-OCC");
        user = username;
        code = c;
        expires = now + 10 * 60_000;
        lastSent = now;
        tries = 0;
        sentTo = mask(email);
    }

    /** Checks the code and sets the new password. Throws a readable error if anything is wrong. */
    public static synchronized void reset(String username, String entered, String newPass) throws Exception {
        try { check(username, entered, newPass); }
        catch (Exception e) { Dao.logAccount(username, "RESET PASSWORD", "By emailed code", e); throw e; }
    }
    private static void check(String username, String entered, String newPass) throws Exception {
        if (code == null || !username.equalsIgnoreCase(user)) throw new Exception("Please request a new code first.");
        if (System.currentTimeMillis() > expires) { clear(); throw new Exception("The code has expired. Please request a new one."); }
        if (++tries > 5) { clear(); throw new Exception("Too many wrong attempts. Please request a new code."); }
        if (!code.equals(entered.trim())) throw new Exception("Incorrect code. Attempts left: " + (5 - tries));
        if (!Dao.resetPassword(username, newPass)) throw new Exception("Could not update the password.");
        clear();
    }

    public static synchronized boolean pending() { return code != null; }
    public static synchronized String sentTo() { return sentTo; }
    private static void clear() { code = null; user = null; }

    private static String mask(String e) {
        int at = e.indexOf('@');
        return at < 1 ? e : e.charAt(0) + "***" + e.substring(at);
    }
}