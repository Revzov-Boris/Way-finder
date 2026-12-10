package edu.rutmiit.demo.demorest;

import com.sun.net.httpserver.HttpServer;
import edu.rutmiit.demo.demorest.service.AnalyticsClient;
import edu.rutmiit.demo.demorest.service.AnalyticsRetry;
import edu.rutmiit.demo.demorest.service.AnalyticsProtection;
import edu.rutmiit.demo.demorest.config.AnalyticsSettings;
import edu.rutmiit.demo.demorest.config.ResilienceSettings;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.security.oauth2.client.*;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class RouteLevelPayloadTest {
    @Test
    void originalRouteLevelPayloadIsReadable() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/internal/routes/", exchange -> {
            byte[] body = "{\"routeId\":42,\"level\":5,\"typeDistance\":\"Local\"}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var registry = new SimpleMeterRegistry();
            var settings = new AnalyticsSettings("http://127.0.0.1:" + server.getAddress().getPort(),
                    Duration.ofMillis(200), Duration.ofMillis(800), Duration.ofMillis(2600),
                    Duration.ofMillis(100), 2, Duration.ZERO, Duration.ofSeconds(1), 0.5);
            var guard = new AnalyticsProtection(new AnalyticsRetry(settings, registry),
                    new ResilienceSettings(10, 5, 50, Duration.ofSeconds(10), 2, 4, 100, Duration.ofSeconds(1)), registry);
            var clients = mock(OAuth2AuthorizedClientManager.class);
            var registration = ClientRegistration.withRegistrationId("analytics").clientId("test")
                    .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS).tokenUri("http://localhost/token").build();
            var token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "test-token",
                    Instant.now(), Instant.now().plusSeconds(60));
            when(clients.authorize(any())).thenReturn(new OAuth2AuthorizedClient(registration, "demo-rest", token));
            var client = new AnalyticsClient(RestClient.create(settings.baseUrl()), guard, clients);
            var body = client.routeLevel(42L, "Local");
            assertThat(body).isNotNull();
            assertThat(body.level()).isEqualTo(5);
            assertThat(body.degraded()).isFalse();
        } finally { server.stop(0); }
    }
}
