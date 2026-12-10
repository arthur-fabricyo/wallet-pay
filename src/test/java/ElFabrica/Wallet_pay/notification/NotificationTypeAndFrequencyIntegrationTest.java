package ElFabrica.Wallet_pay.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ElFabrica.Wallet_pay.notification.push.PushMessage;
import ElFabrica.Wallet_pay.notification.service.NotificationDigestJob;
import ElFabrica.Wallet_pay.notification.service.NotificationDispatcher;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.CapturingPushGateway;
import ElFabrica.Wallet_pay.support.MailpitClient;
import ElFabrica.Wallet_pay.support.TestUser;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class NotificationTypeAndFrequencyIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private NotificationDispatcher dispatcher;

    @Autowired
    private NotificationDigestJob digestJob;

    @Autowired
    private CapturingPushGateway pushGateway;

    @Autowired
    private MailpitClient mailpitClient;

    @BeforeEach
    void resetCaptures() {
        pushGateway.sent.clear();
        mailpitClient.clear();
    }

    private void notify(TestUser user, String kind, String title, String at) {
        clock.setInstant(Instant.parse(at));
        dispatcher.dispatch(new Notification(UUID.randomUUID(), user.userId(), kind, title, "Corpo de " + title));
    }

    private ResultActions putJson(TestUser user, String path, String json) throws Exception {
        return mockMvc.perform(put(path).header("Authorization", bearer(user))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    // --- types ---

    @Test
    void typesDefaultToEnabledAndTransferSentIsLocked() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");

        mockMvc.perform(get("/notifications/preferences/types").header("Authorization", bearer(ana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.type=='TRANSFER_SENT')].enabled").value(true))
                .andExpect(jsonPath("$[?(@.type=='TRANSFER_SENT')].userControllable").value(false))
                .andExpect(jsonPath("$[?(@.type=='TRANSFER_RECEIVED')].enabled").value(true))
                .andExpect(jsonPath("$[?(@.type=='DEPOSIT_COMPLETED')].userControllable").value(true));
        putJson(ana, "/notifications/preferences/types/TRANSFER_SENT", "{\"enabled\": false}")
                .andExpect(status().isBadRequest());
        putJson(ana, "/notifications/preferences/types/NOPE", "{\"enabled\": false}")
                .andExpect(status().isBadRequest());
        putJson(ana, "/notifications/preferences/types/DEPOSIT_COMPLETED", "{}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void mutedTypeSkipsEveryChannelButStaysInHistory() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true}").andExpect(status().isOk());
        putJson(ana, "/notifications/preferences/types/DEPOSIT_COMPLETED", "{\"enabled\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false));

        notify(ana, Notification.DEPOSIT_COMPLETED, "deposito", "2026-11-04T10:00:00Z");
        notify(ana, Notification.TRANSFER_RECEIVED, "recebida", "2026-11-04T11:00:00Z");

        assertThat(pushGateway.sent).extracting(PushMessage::title).containsExactly("recebida");
        assertThat(mailpitClient.messages()).singleElement()
                .satisfies(message -> assertThat(message.subject()).isEqualTo("Você recebeu uma transferência"));
        mockMvc.perform(get("/notifications").header("Authorization", bearer(ana)))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    @Test
    void typePreferencesAreIsolatedPerUser() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        TestUser bruno = createVerifiedUser("Bruno", "0.00");
        putJson(ana, "/notifications/preferences/types/DEPOSIT_COMPLETED", "{\"enabled\": false}")
                .andExpect(status().isOk());

        notify(bruno, Notification.DEPOSIT_COMPLETED, "deposito", "2026-11-04T10:00:00Z");

        assertThat(pushGateway.sent).hasSize(1);
    }

    // --- frequency ---

    @Test
    void channelsReportFrequencyAndPushCannotBeChanged() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");

        mockMvc.perform(get("/notifications/preferences").header("Authorization", bearer(ana)))
                .andExpect(jsonPath("$[?(@.channel=='PUSH')].frequency").value("IMMEDIATE"))
                .andExpect(jsonPath("$[?(@.channel=='EMAIL')].frequency").value("IMMEDIATE"));
        putJson(ana, "/notifications/preferences/PUSH", "{\"enabled\": true, \"frequency\": \"DAILY_DIGEST\"}")
                .andExpect(status().isBadRequest());
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true, \"frequency\": \"WEEKLY\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void frequencyIsKeptWhenOnlyEnabledChanges() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        clock.setInstant(Instant.parse("2026-11-04T09:00:00Z"));
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true, \"frequency\": \"DAILY_DIGEST\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.frequency").value("DAILY_DIGEST"));

        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(false))
                .andExpect(jsonPath("$.frequency").value("DAILY_DIGEST"));
    }

    @Test
    void dailyDigestHoldsEmailsAndSendsOneSummary() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        clock.setInstant(Instant.parse("2026-11-04T09:00:00Z"));
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true, \"frequency\": \"DAILY_DIGEST\"}")
                .andExpect(status().isOk());

        notify(ana, Notification.DEPOSIT_COMPLETED, "Depósito confirmado", "2026-11-04T10:00:00Z");
        notify(ana, Notification.TRANSFER_RECEIVED, "Transferência recebida", "2026-11-04T11:00:00Z");
        assertThat(pushGateway.sent).as("push stays immediate").hasSize(2);
        assertThat(mailpitClient.messages()).as("no immediate e-mail").isEmpty();

        clock.setInstant(Instant.parse("2026-11-05T11:00:00Z"));
        assertThat(digestJob.run().sent()).isEqualTo(1);

        assertThat(mailpitClient.messages()).singleElement().satisfies(message -> {
            assertThat(message.to()).isEqualTo(ana.email());
            assertThat(message.subject()).isEqualTo("Seu resumo diário do Wallet Pay");
            assertThat(message.body())
                    .contains("04/11/2026 07:00 · Depósito confirmado: Corpo de Depósito confirmado")
                    .contains("04/11/2026 08:00 · Transferência recebida: Corpo de Transferência recebida");
        });
    }

    @Test
    void nextDigestOnlyHasNewNotifications() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        clock.setInstant(Instant.parse("2026-11-04T09:00:00Z"));
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true, \"frequency\": \"DAILY_DIGEST\"}")
                .andExpect(status().isOk());
        notify(ana, Notification.DEPOSIT_COMPLETED, "antiga", "2026-11-04T10:00:00Z");
        clock.setInstant(Instant.parse("2026-11-04T23:00:00Z"));
        digestJob.run();
        mailpitClient.clear();

        clock.setInstant(Instant.parse("2026-11-05T23:00:00Z"));
        assertThat(digestJob.run().sent()).as("nothing new, no e-mail").isZero();
        notify(ana, Notification.DEPOSIT_COMPLETED, "nova", "2026-11-06T10:00:00Z");
        clock.setInstant(Instant.parse("2026-11-06T23:00:00Z"));
        digestJob.run();

        assertThat(mailpitClient.messages()).singleElement().satisfies(message -> assertThat(message.body())
                .contains("nova").doesNotContain("antiga"));
    }

    @Test
    void switchingToDigestDoesNotResendEarlierEmails() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true}").andExpect(status().isOk());
        notify(ana, Notification.DEPOSIT_COMPLETED, "imediata", "2026-11-04T10:00:00Z");
        clock.setInstant(Instant.parse("2026-11-04T12:00:00Z"));
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true, \"frequency\": \"DAILY_DIGEST\"}")
                .andExpect(status().isOk());
        notify(ana, Notification.DEPOSIT_COMPLETED, "resumida", "2026-11-04T13:00:00Z");
        mailpitClient.clear();

        clock.setInstant(Instant.parse("2026-11-04T23:00:00Z"));
        digestJob.run();

        assertThat(mailpitClient.messages()).singleElement().satisfies(message -> assertThat(message.body())
                .contains("resumida").doesNotContain("imediata"));
    }

    @Test
    void digestSkipsMutedTypesAndUsersWithoutDigest() throws Exception {
        TestUser ana = createVerifiedUser("Ana", "0.00");
        TestUser bruno = createVerifiedUser("Bruno", "0.00");
        clock.setInstant(Instant.parse("2026-11-04T09:00:00Z"));
        putJson(ana, "/notifications/preferences/EMAIL", "{\"enabled\": true, \"frequency\": \"DAILY_DIGEST\"}")
                .andExpect(status().isOk());
        putJson(ana, "/notifications/preferences/types/DEPOSIT_COMPLETED", "{\"enabled\": false}")
                .andExpect(status().isOk());
        putJson(bruno, "/notifications/preferences/EMAIL", "{\"enabled\": true}").andExpect(status().isOk());

        notify(ana, Notification.DEPOSIT_COMPLETED, "silenciada", "2026-11-04T10:00:00Z");
        notify(bruno, Notification.DEPOSIT_COMPLETED, "imediata", "2026-11-04T10:00:00Z");
        mailpitClient.clear();
        clock.setInstant(Instant.parse("2026-11-04T23:00:00Z"));

        assertThat(digestJob.run().sent()).isZero();
        assertThat(mailpitClient.messages()).isEmpty();
    }
}
