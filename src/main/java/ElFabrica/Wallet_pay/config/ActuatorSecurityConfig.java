package ElFabrica.Wallet_pay.config;

import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Actuator access. Health is public. The operational endpoints (outbox, deadletters) have no user-level
 * authorization: they are open only when the actuator runs on its own management port, which must be reachable from
 * the internal network only. If the management port is the application port, they are denied.
 */
@Configuration
public class ActuatorSecurityConfig {

    @Bean
    @Order(1)
    SecurityFilterChain actuatorSecurityFilterChain(HttpSecurity http, Environment environment) throws Exception {
        boolean separatePort = ManagementPortType.get(environment) == ManagementPortType.DIFFERENT;
        return http
                .securityMatcher(EndpointRequest.toAnyEndpoint())
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> {
                    authorize.requestMatchers(EndpointRequest.to("health")).permitAll();
                    if (separatePort) {
                        authorize.anyRequest().permitAll();
                    } else {
                        authorize.anyRequest().denyAll();
                    }
                })
                .build();
    }
}
