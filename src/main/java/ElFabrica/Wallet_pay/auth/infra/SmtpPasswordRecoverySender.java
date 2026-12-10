package ElFabrica.Wallet_pay.auth.infra;

import ElFabrica.Wallet_pay.auth.service.PasswordRecoverySender;
import ElFabrica.Wallet_pay.common.email.AfterCommitEmailSender;
import ElFabrica.Wallet_pay.common.email.EmailMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** E-mails the password reset link once the token is committed. Replaces the old log-only sender (B04). */
@Component
public class SmtpPasswordRecoverySender implements PasswordRecoverySender {

    static final String SUBJECT = "Redefinição de senha do Wallet Pay";

    private final AfterCommitEmailSender emailSender;
    private final String appBaseUrl;

    public SmtpPasswordRecoverySender(AfterCommitEmailSender emailSender,
            @Value("${walletpay.app.base-url}") String appBaseUrl) {
        this.emailSender = emailSender;
        this.appBaseUrl = appBaseUrl.endsWith("/") ? appBaseUrl.substring(0, appBaseUrl.length() - 1) : appBaseUrl;
    }

    @Override
    public void sendPasswordRecovery(String email, String token) {
        // The token is URL-safe Base64, so it goes into the link as is.
        String link = appBaseUrl + "/redefinir-senha?token=" + token;
        emailSender.send(new EmailMessage(email, SUBJECT,
                "Olá!\n\nRecebemos um pedido para redefinir a senha da sua conta no Wallet Pay. Acesse:\n" + link
                        + "\n\nSe preferir, use o código: " + token
                        + "\n\nSe não foi você, ignore esta mensagem: sua senha continua a mesma.\n"),
                "password-recovery");
    }
}
