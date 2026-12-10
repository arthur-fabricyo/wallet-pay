package ElFabrica.Wallet_pay.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ElFabrica.Wallet_pay.notification.service.NotificationDispatcher;
import ElFabrica.Wallet_pay.support.AbstractIntegrationTest;
import ElFabrica.Wallet_pay.support.CapturingPushGateway;
import ElFabrica.Wallet_pay.support.TestUser;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class NotificationHistoryIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private NotificationDispatcher dispatcher;

    @Autowired
    private CapturingPushGateway pushGateway;

    @BeforeEach
    void resetCaptures() {
        pushGateway.sent.clear();
    }

    private void notify(TestUser user, String title, String at) {
        clock.setInstant(Instant.parse(at));
        dispatcher.dispatch(new Notification(UUID.randomUUID(), user.userId(), Notification.DEPOSIT_COMPLETED, title,
                "Corpo de " + title));
    }

    private String idOf(TestUser user, String title) {
        return jdbcTemplate.queryForObject("select id::text from notifications where user_id = ? and title = ?",
                String.class, user.userId(), title);
    }

    @Test
    void listsOnlyTheUsersNotificationsNewestFirst() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        TestUser bruno = createVerifiedUser("Bruno Lima", "0.00");
        notify(ana, "primeira", "2026-11-04T10:00:00Z");
        notify(ana, "segunda", "2026-11-04T11:00:00Z");
        notify(bruno, "do bruno", "2026-11-04T12:00:00Z");

        mockMvc.perform(get("/notifications").header("Authorization", bearer(ana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.unread").value(2))
                .andExpect(jsonPath("$.items", hasSize(2)))
                .andExpect(jsonPath("$.items[0].title").value("segunda"))
                .andExpect(jsonPath("$.items[0].kind").value("DEPOSIT_COMPLETED"))
                .andExpect(jsonPath("$.items[0].body").value("Corpo de segunda"))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-11-04T11:00:00Z"))
                .andExpect(jsonPath("$.items[0].readAt").value(nullValue()))
                .andExpect(jsonPath("$.items[1].title").value("primeira"));
    }

    @Test
    void historyIsKeptEvenWhenNoChannelIsUsed() {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        notify(ana, "x", "2026-11-04T10:00:00Z");

        assertThat(pushGateway.sent).hasSize(1);
        assertThat(idOf(ana, "x")).isNotNull();
    }

    @Test
    void paginates() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        for (int i = 0; i < 5; i++) {
            notify(ana, "n" + i, "2026-11-04T1" + i + ":00:00Z");
        }

        mockMvc.perform(get("/notifications").param("page", "1").param("size", "2")
                        .header("Authorization", bearer(ana)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.items[0].title").value("n2"))
                .andExpect(jsonPath("$.items[1].title").value("n1"));
    }

    @Test
    void rejectsInvalidPaging() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");

        mockMvc.perform(get("/notifications").param("size", "0").header("Authorization", bearer(ana)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        mockMvc.perform(get("/notifications").param("size", "101").header("Authorization", bearer(ana)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/notifications").param("page", "-1").header("Authorization", bearer(ana)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void redeliveredEventKeepsASingleEntry() {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        Notification notification = new Notification(UUID.randomUUID(), ana.userId(),
                Notification.DEPOSIT_COMPLETED, "t", "b");

        dispatcher.dispatch(notification);
        dispatcher.dispatch(notification);

        assertThat(jdbcTemplate.queryForObject("select count(*) from notifications where user_id = ?", Long.class,
                ana.userId())).isEqualTo(1);
    }

    @Test
    void marksOneAsReadAndFiltersUnread() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        notify(ana, "lida", "2026-11-04T10:00:00Z");
        notify(ana, "nova", "2026-11-04T11:00:00Z");
        clock.setInstant(Instant.parse("2026-11-05T09:00:00Z"));

        mockMvc.perform(post("/notifications/" + idOf(ana, "lida") + "/read").header("Authorization", bearer(ana)))
                .andExpect(status().isNoContent());
        clock.setInstant(Instant.parse("2026-11-06T09:00:00Z"));
        mockMvc.perform(post("/notifications/" + idOf(ana, "lida") + "/read").header("Authorization", bearer(ana)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/notifications").header("Authorization", bearer(ana)))
                .andExpect(jsonPath("$.unread").value(1))
                .andExpect(jsonPath("$.items[1].readAt").value("2026-11-05T09:00:00Z"));
        mockMvc.perform(get("/notifications").param("unreadOnly", "true").header("Authorization", bearer(ana)))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].title").value("nova"));
    }

    @Test
    void marksAllAsRead() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        notify(ana, "a", "2026-11-04T10:00:00Z");
        notify(ana, "b", "2026-11-04T11:00:00Z");

        mockMvc.perform(post("/notifications/read").header("Authorization", bearer(ana)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/notifications").header("Authorization", bearer(ana)))
                .andExpect(jsonPath("$.unread").value(0))
                .andExpect(jsonPath("$.items[0].readAt").value(notNullValue()))
                .andExpect(jsonPath("$.items[1].readAt").value(notNullValue()));
    }

    @Test
    void cannotReadSomeoneElsesNotification() throws Exception {
        TestUser ana = createVerifiedUser("Ana Souza", "0.00");
        TestUser bruno = createVerifiedUser("Bruno Lima", "0.00");
        notify(bruno, "do bruno", "2026-11-04T10:00:00Z");

        mockMvc.perform(post("/notifications/" + idOf(bruno, "do bruno") + "/read")
                        .header("Authorization", bearer(ana)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOTIFICATION_NOT_FOUND"));
        mockMvc.perform(post("/notifications/" + UUID.randomUUID() + "/read").header("Authorization", bearer(ana)))
                .andExpect(status().isNotFound());
        assertThat(jdbcTemplate.queryForObject("select read_at is null from notifications", Boolean.class)).isTrue();
    }

    @Test
    void requiresAuthentication() throws Exception {
        mockMvc.perform(get("/notifications")).andExpect(status().isUnauthorized());
    }
}
