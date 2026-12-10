package ElFabrica.Wallet_pay.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import ElFabrica.Wallet_pay.auth.infra.SmtpEmailVerificationSender;
import ElFabrica.Wallet_pay.auth.infra.SmtpPasswordRecoverySender;
import ElFabrica.Wallet_pay.common.email.AfterCommitEmailSender;
import ElFabrica.Wallet_pay.common.email.EmailMessage;
import ElFabrica.Wallet_pay.common.email.EmailSendException;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.MailpitClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The real account e-mail senders (the rest of the suite uses capturing ones): sent through SMTP only after the
 * transaction commits, never on rollback, and an SMTP failure does not reach the caller.
 */
class AccountEmailIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private SmtpEmailVerificationSender verificationSender;

    @Autowired
    private SmtpPasswordRecoverySender recoverySender;

    @Autowired
    private MailpitClient mailpitClient;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private TransactionTemplate tx;

    @BeforeEach
    void setUp() {
        mailpitClient.clear();
        tx = new TransactionTemplate(transactionManager);
    }

    @Test
    void verificationEmailCarriesTheLinkAndTheCode() {
        tx.executeWithoutResult(status -> verificationSender.sendVerification("ana@email.com", "tok_123-abc"));

        assertThat(mailpitClient.messages()).singleElement().satisfies(message -> {
            assertThat(message.to()).isEqualTo("ana@email.com");
            assertThat(message.subject()).isEqualTo("Confirme seu e-mail no Wallet Pay");
            assertThat(message.body())
                    .contains("http://localhost:3000/verificar-email?token=tok_123-abc")
                    .contains("use este código no app: tok_123-abc")
                    .contains("O link vale por 24 horas");
            assertThat(message.html())
                    .contains("href=\"http://localhost:3000/verificar-email?token=tok_123-abc\"")
                    .contains("Confirmar e-mail");
        });
    }

    @Test
    void passwordRecoveryEmailCarriesTheLink() {
        tx.executeWithoutResult(status -> recoverySender.sendPasswordRecovery("ana@email.com", "tok_456"));

        assertThat(mailpitClient.messages()).singleElement().satisfies(message -> {
            assertThat(message.subject()).isEqualTo("Redefinição de senha do Wallet Pay");
            assertThat(message.body()).contains("http://localhost:3000/redefinir-senha?token=tok_456")
                    .contains("O link vale por 30 minutos");
            assertThat(message.html()).contains("Criar nova senha");
        });
    }

    @Test
    void nothingIsSentWhenTheTransactionRollsBack() {
        tx.executeWithoutResult(status -> {
            verificationSender.sendVerification("ana@email.com", "tok_rolled_back");
            status.setRollbackOnly();
        });

        assertThat(mailpitClient.messages()).isEmpty();
    }

    @Test
    void outsideATransactionItIsSentRightAway() {
        verificationSender.sendVerification("ana@email.com", "tok_now");

        assertThat(mailpitClient.messages()).hasSize(1);
    }

    @Test
    void smtpFailureDoesNotReachTheCaller() {
        AfterCommitEmailSender failing = new AfterCommitEmailSender(message -> {
            throw new EmailSendException("SMTP down", null);
        });

        assertThatCode(() -> tx.executeWithoutResult(status ->
                failing.send(new EmailMessage("ana@email.com", "Assunto", "Corpo"), "test")))
                .doesNotThrowAnyException();
        assertThatCode(() -> failing.send(new EmailMessage("ana@email.com", "Assunto", "Corpo"), "test"))
                .doesNotThrowAnyException();
    }
}
