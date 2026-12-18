package utangpal;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.util.Properties;

/** Gmail (SMTP) sender */
public class Notifier {
    public static void email(String to, String subject, String body) throws Exception {
        if (Config.get("mail.user").isEmpty() || Config.get("mail.user").startsWith("youraccount"))
            throw new Exception("Gmail is not set up in config.properties");
        Properties p = new Properties();
        p.put("mail.smtp.auth", "true");
        p.put("mail.smtp.starttls.enable", "true");
        p.put("mail.smtp.host", "smtp.gmail.com");
        p.put("mail.smtp.port", "587");
        Session s = Session.getInstance(p, new Authenticator() {
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(Config.get("mail.user"), Config.get("mail.apppass"));
            }
        });
        MimeMessage m = new MimeMessage(s);
        m.setFrom(new InternetAddress(Config.get("mail.user"), "PautangPal"));
        m.setRecipients(Message.RecipientType.TO, InternetAddress.parse(to));
        m.setSubject(subject, "UTF-8");
        m.setText(body, "UTF-8");
        Transport.send(m);
    }
}
