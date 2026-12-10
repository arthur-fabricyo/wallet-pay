package ElFabrica.Wallet_pay.config;

import static org.assertj.core.api.Assertions.assertThat;

import ElFabrica.Wallet_pay.support.IntegrationTestConfiguration;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

/** Real servers: operational endpoints answer on the management port without a token and not on the API port. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = {
        "management.server.port=0",
        "walletpay.events.outbox.poll-delay=PT1H",
        "walletpay.events.monitor.interval=PT1H",
        "walletpay.events.namespace=${random.uuid}"
})
@Import(IntegrationTestConfiguration.class)
class ActuatorManagementPortIntegrationTest {

    @LocalServerPort
    private int serverPort;

    @LocalManagementPort
    private int managementPort;

    private final HttpClient http = HttpClient.newHttpClient();

    private HttpResponse<String> send(String method, int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .header("Content-Type", "application/json")
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void operationalEndpointsAnswerOnTheManagementPort() throws Exception {
        HttpResponse<String> outbox = send("GET", managementPort, "/actuator/outbox");
        assertThat(outbox.statusCode()).isEqualTo(200);
        assertThat(outbox.body()).contains("\"pending\"").contains("\"parked\"");

        assertThat(send("GET", managementPort, "/actuator/deadletters").statusCode()).isEqualTo(200);
        assertThat(send("GET", managementPort, "/actuator/health").statusCode()).isEqualTo(200);
        assertThat(send("GET", managementPort, "/actuator/metrics/walletpay.outbox.pending").statusCode())
                .isEqualTo(200);
        assertThat(send("POST", managementPort, "/actuator/outbox/" + java.util.UUID.randomUUID()).statusCode())
                .isEqualTo(404);
    }

    @Test
    void operationalEndpointsAreNotOnTheApiPort() throws Exception {
        assertThat(send("GET", serverPort, "/actuator/outbox").statusCode()).isIn(401, 404);
        assertThat(send("GET", serverPort, "/actuator/deadletters").statusCode()).isIn(401, 404);
        assertThat(send("GET", serverPort, "/actuator/metrics").statusCode()).isIn(401, 404);
    }
}
