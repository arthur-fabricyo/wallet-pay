package ElFabrica.Wallet_pay.common.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sends an e-mail only once the surrounding transaction commits, and never lets a send failure reach the caller: the
 * data the e-mail points to (a token, for instance) must exist before the e-mail does, and an SMTP outage must not roll
 * back the operation. Without a transaction the e-mail goes out right away. Failures are logged without the content.
 */
@Component
public class AfterCommitEmailSender {

    private static final Logger log = LoggerFactory.getLogger(AfterCommitEmailSender.class);

    private final EmailSender emailSender;

    public AfterCommitEmailSender(EmailSender emailSender) {
        this.emailSender = emailSender;
    }

    /** @param purpose short label for the log (e.g. "email-verification"); never the content */
    public void send(EmailMessage message, String purpose) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    sendQuietly(message, purpose);
                }
            });
        } else {
            sendQuietly(message, purpose);
        }
    }

    private void sendQuietly(EmailMessage message, String purpose) {
        try {
            emailSender.send(message);
        } catch (RuntimeException e) {
            log.warn("Could not send the {} e-mail; the user can ask for it again: {}", purpose,
                    e.getClass().getSimpleName());
        }
    }
}
