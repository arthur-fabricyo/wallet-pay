package ElFabrica.Wallet_pay.auth.infra;

import ElFabrica.Wallet_pay.auth.service.EmailVerificationSender;
import ElFabrica.Wallet_pay.common.email.AfterCommitEmailSender;
import ElFabrica.Wallet_pay.common.email.EmailMessage;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** E-mails the verification link once the token is committed. Replaces the old log-only sender (B04). */
@Component
public class SmtpEmailVerificationSender implements EmailVerificationSender {

    static final String SUBJECT = "Confirme seu e-mail no Wallet Pay";

    private final AfterCommitEmailSender emailSender;
    private final String appBaseUrl;

    public SmtpEmailVerificationSender(AfterCommitEmailSender emailSender,
            @Value("${walletpay.app.base-url}") String appBaseUrl) {
        this.emailSender = emailSender;
        this.appBaseUrl = appBaseUrl.endsWith("/") ? appBaseUrl.substring(0, appBaseUrl.length() - 1) : appBaseUrl;
    }

    @Override
    public void sendVerification(String email, String token) {
        // The token is URL-safe Base64, so it goes into the link as is.
        String link = appBaseUrl + "/verificar-email?token=" + token;
        emailSender.send(new EmailMessage(email, SUBJECT,
                "Olá!\n\nPara confirmar seu e-mail no Wallet Pay, acesse:\n" + link
                        + "\n\nSe preferir, use o código: " + token
                        + "\n\nSe você não criou uma conta, ignore esta mensagem.\n"),
                "email-verification");
    }
}
