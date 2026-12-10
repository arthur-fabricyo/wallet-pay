package ElFabrica.Wallet_pay.notification.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class NotificationTextTest {

    @Test
    void displayNameFlattensEveryLineBreak() {
        assertThat(NotificationText.displayName("Ana\r\nSouza")).isEqualTo("Ana Souza");
        assertThat(NotificationText.displayName("Ana\u0085Souza")).isEqualTo("Ana Souza");
        assertThat(NotificationText.displayName("Ana Souza")).isEqualTo("Ana Souza");
        assertThat(NotificationText.displayName("Ana Souza\t")).isEqualTo("Ana Souza");
    }

    @Test
    void displayNameKeepsAccentsAndRegularSpaces() {
        assertThat(NotificationText.displayName("João da Conceição")).isEqualTo("João da Conceição");
    }

    @Test
    void formatsBrl() {
        assertThat(NotificationText.brl("1234.5")).isEqualTo("R$ 1.234,50");
    }
}
