package ElFabrica.Wallet_pay.notification.channel;

import ElFabrica.Wallet_pay.common.email.EmailTemplate;
import ElFabrica.Wallet_pay.common.email.EmailSender;
import ElFabrica.Wallet_pay.notification.Notification;
import ElFabrica.Wallet_pay.notification.NotificationChannelType;
import ElFabrica.Wallet_pay.user.repository.UserRepository;
import org.springframework.stereotype.Component;

/**
 * Sends the notification to the user's registered e-mail. The subject is fixed per notification kind, so no user
 * data can reach the headers.
 */
@Component
public class EmailChannel implements NotificationChannel {

    private final EmailSender emailSender;
    private final UserRepository userRepository;

    public EmailChannel(EmailSender emailSender, UserRepository userRepository) {
        this.emailSender = emailSender;
        this.userRepository = userRepository;
    }

    @Override
    public NotificationChannelType type() {
        return NotificationChannelType.EMAIL;
    }

    @Override
    public void deliver(Notification notification) {
        String to = userRepository.findById(notification.userId())
                .orElseThrow(() -> new IllegalStateException("Unknown user " + notification.userId()))
                .getEmail();
        emailSender.send(EmailTemplate.titled(notification.title())
                .paragraph(notification.body())
                .footer("Você recebe este e-mail porque ativou as notificações por e-mail. Para mudar, ajuste suas"
                        + " preferências no app.")
                .to(to, subjectFor(notification.kind())));
    }

    private static String subjectFor(String kind) {
        return switch (kind) {
            case Notification.TRANSFER_RECEIVED -> "Você recebeu uma transferência";
            case Notification.TRANSFER_SENT -> "Transferência enviada";
            case Notification.DEPOSIT_COMPLETED -> "Depósito confirmado";
            default -> "Notificação do Wallet Pay";
        };
    }
}
