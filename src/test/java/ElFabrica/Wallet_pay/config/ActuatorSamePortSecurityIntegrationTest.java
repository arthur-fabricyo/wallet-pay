package ElFabrica.Wallet_pay.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ElFabrica.Wallet_pay.support.IntegrationTestConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Misconfiguration guard: if the actuator shares the API port, the operational endpoints are denied to everyone. */
@SpringBootTest(properties = {
        "server.port=8080",
        "management.server.port=8080",
        "walletpay.events.outbox.poll-delay=PT1H",
        "walletpay.events.monitor.interval=PT1H",
        "walletpay.events.namespace=${random.uuid}"
})
@AutoConfigureMockMvc
@Import(IntegrationTestConfiguration.class)
class ActuatorSamePortSecurityIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void healthStaysPublic() throws Exception {
        mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void operationalEndpointsAreDenied() throws Exception {
        mockMvc.perform(get("/actuator/outbox")).andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/deadletters")).andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isForbidden());
        mockMvc.perform(post("/actuator/outbox/00000000-0000-0000-0000-000000000000"))
                .andExpect(status().isForbidden());
    }
}
