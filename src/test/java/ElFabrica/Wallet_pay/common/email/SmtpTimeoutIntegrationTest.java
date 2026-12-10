package ElFabrica.Wallet_pay.common.email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.List;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** A stalled SMTP server (accepts the connection and never answers) fails the send instead of hanging forever. */
class SmtpTimeoutIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private JavaMailSenderImpl mailSender;

    @Test
    void mailSenderHasTimeouts() {
        Properties properties = mailSender.getJavaMailProperties();
        assertThat(properties.getProperty("mail.smtp.connectiontimeout")).isNotBlank();
        assertThat(properties.getProperty("mail.smtp.timeout")).isNotBlank();
        assertThat(properties.getProperty("mail.smtp.writetimeout")).isNotBlank();
    }

    @Test
    void stalledServerFailsTheSend() throws Exception {
        List<Socket> accepted = new CopyOnWriteArrayList<>();
        try (ServerSocket silent = new ServerSocket(0)) {
            Thread acceptor = Thread.ofVirtual().start(() -> {
                try {
                    while (true) {
                        accepted.add(silent.accept());
                    }
                } catch (Exception ignored) {
                    // socket closed at the end of the test
                }
            });

            JavaMailSenderImpl stalled = new JavaMailSenderImpl();
            stalled.setHost("localhost");
            stalled.setPort(silent.getLocalPort());
            Properties properties = new Properties();
            properties.putAll(mailSender.getJavaMailProperties());
            properties.setProperty("mail.smtp.timeout", "500");
            stalled.setJavaMailProperties(properties);
            EmailSender sender = new SmtpEmailSender(stalled, "no-reply@walletpay.local");

            long start = System.nanoTime();
            assertThatThrownBy(() -> sender.send(new EmailMessage("ana@email.com", "Assunto", "Corpo")))
                    .isInstanceOf(EmailSendException.class);
            assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(5_000);

            silent.close();
            acceptor.join(1_000);
        } finally {
            for (Socket socket : accepted) {
                socket.close();
            }
        }
    }
}
