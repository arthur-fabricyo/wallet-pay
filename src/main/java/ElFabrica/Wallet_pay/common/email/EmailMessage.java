package ElFabrica.Wallet_pay.common.email;

import java.util.regex.Pattern;

/** @param html optional HTML alternative of {@code body}; when present the e-mail goes out as multipart */
public record EmailMessage(String to, String subject, String body, String html) {

    private static final Pattern SIMPLE_ADDRESS = Pattern.compile("^[^\s@,;<>]+@[^\s@,;<>]+$");

    public EmailMessage {
        if (to == null || !SIMPLE_ADDRESS.matcher(to).matches()) {
            throw new IllegalArgumentException("Invalid e-mail recipient");
        }
        if (subject == null || subject.indexOf('\r') >= 0 || subject.indexOf('\n') >= 0) {
            throw new IllegalArgumentException("E-mail subject must be a single line");
        }
        if (body == null) {
            throw new IllegalArgumentException("E-mail body is required");
        }
    }

    /** Plain text only. */
    public EmailMessage(String to, String subject, String body) {
        this(to, subject, body, null);
    }
}
