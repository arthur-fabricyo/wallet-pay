package ElFabrica.Wallet_pay.auth.infra;

import ElFabrica.Wallet_pay.auth.service.PasswordRecoverySender;
import ElFabrica.Wallet_pay.common.email.AfterCommitEmailSender;
import ElFabrica.Wallet_pay.common.email.EmailTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** E-mails the password reset link once the token is committed (B04), in the shared layout (B06). */
@Component
public class SmtpPasswordRecoverySender implements PasswordRecoverySender {

    static final String SUBJECT = "Redefinição de senha do Wallet Pay";

    private final AfterCommitEmailSender emailSender;
    private final String appBaseUrl;
    private final long tokenTtlMinutes;

    public SmtpPasswordRecoverySender(AfterCommitEmailSender emailSender,
            @Value("${walletpay.app.base-url}") String appBaseUrl,
            @Value("${wallet-pay.password-recovery.token-ttl-minutes:30}") long tokenTtlMinutes) {
        this.emailSender = emailSender;
        this.appBaseUrl = appBaseUrl.endsWith("/") ? appBaseUrl.substring(0, appBaseUrl.length() - 1) : appBaseUrl;
        this.tokenTtlMinutes = tokenTtlMinutes;
    }

    @Override
    public void sendPasswordRecovery(String email, String token) {
        // The token is URL-safe Base64, so it goes into the link as is.
        String link = appBaseUrl + "/redefinir-senha?token=" + token;
        emailSender.send(EmailTemplate.titled("Redefinir sua senha")
                .paragraph("Recebemos um pedido para redefinir a senha da sua conta no Wallet Pay.")
                .button("Criar nova senha", link)
                .code("Se o botão não funcionar, use este código no app", token)
                .paragraph("O link vale por " + AccountEmailText.minutes(tokenTtlMinutes)
                        + " e só pode ser usado uma vez. Ao trocar a senha, as sessões abertas em outros"
                        + " aparelhos são encerradas.")
                .footer("Se não foi você, ignore este e-mail: sua senha continua a mesma.")
                .to(email, SUBJECT), "password-recovery");
    }
}
