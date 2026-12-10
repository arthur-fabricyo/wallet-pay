package ElFabrica.Wallet_pay.auth.infra;

import ElFabrica.Wallet_pay.auth.service.EmailVerificationSender;
import ElFabrica.Wallet_pay.common.email.AfterCommitEmailSender;
import ElFabrica.Wallet_pay.common.email.EmailTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** E-mails the verification link once the token is committed (B04), in the shared layout (B06). */
@Component
public class SmtpEmailVerificationSender implements EmailVerificationSender {

    static final String SUBJECT = "Confirme seu e-mail no Wallet Pay";

    private final AfterCommitEmailSender emailSender;
    private final String appBaseUrl;
    private final long tokenTtlHours;

    public SmtpEmailVerificationSender(AfterCommitEmailSender emailSender,
            @Value("${walletpay.app.base-url}") String appBaseUrl,
            @Value("${wallet-pay.email-verification.token-ttl-hours:24}") long tokenTtlHours) {
        this.emailSender = emailSender;
        this.appBaseUrl = appBaseUrl.endsWith("/") ? appBaseUrl.substring(0, appBaseUrl.length() - 1) : appBaseUrl;
        this.tokenTtlHours = tokenTtlHours;
    }

    @Override
    public void sendVerification(String email, String token) {
        // The token is URL-safe Base64, so it goes into the link as is.
        String link = appBaseUrl + "/verificar-email?token=" + token;
        emailSender.send(EmailTemplate.titled("Confirme seu e-mail")
                .paragraph("Olá! Falta só um passo para ativar sua conta no Wallet Pay: confirme que este e-mail é seu.")
                .button("Confirmar e-mail", link)
                .code("Se o botão não funcionar, use este código no app", token)
                .paragraph("O link vale por " + AccountEmailText.hours(tokenTtlHours)
                        + ". Depois disso, peça um novo no app.")
                .footer("Se você não criou uma conta no Wallet Pay, ignore este e-mail.")
                .to(email, SUBJECT), "email-verification");
    }
}
