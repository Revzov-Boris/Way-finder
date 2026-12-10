package edu.rutmiit.demo.demorest.service;

import edu.rutmiit.demo.demorest.controllers.RouteLevelResponse;
import edu.rutmiit.demo.demorest.exception.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.security.oauth2.core.OAuth2AuthorizationException;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClientManager;
import org.springframework.security.oauth2.client.OAuth2AuthorizeRequest;
import org.springframework.http.HttpStatus;


@Service
@Profile("!session-auth")
public class AnalyticsClient {
    private static final Logger log = LoggerFactory.getLogger(AnalyticsClient.class);
    private final RestClient analyticsRestClient;
    private final AnalyticsProtection protection;
    private final OAuth2AuthorizedClientManager clients;

    public AnalyticsClient(RestClient analyticsRestClient, AnalyticsProtection protection,
                           OAuth2AuthorizedClientManager clients) {
        this.analyticsRestClient = analyticsRestClient;
        this.protection = protection;
        this.clients = clients;
    }

    public RouteLevelResponse routeLevel(Long id, String typeDistance) {
        log.info("Calling analytic-rest routeId={}", id);
        try {
            // Получение/обновление токена не повторяется вместе с бизнес-GET.
            var client = clients.authorize(OAuth2AuthorizeRequest.withClientRegistrationId("analytics")
                    .principal("demo-rest").build());
            if (client == null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Не удалось получить сервисную идентичность");
            }
            return protection.execute(id, typeDistance, () -> {
                var response = analyticsRestClient.get()
                        .uri(uri -> uri.path("/internal/routes/{id}/level")
                            .queryParam("typeDistance", "{typeDistance}").build(id, typeDistance))
                        .headers(headers -> headers.setBearerAuth(client.getAccessToken().getTokenValue()))
                        .retrieve()
                        .body(RouteLevelPayload.class);
                if (response == null) {
                    throw new ApiException(HttpStatus.BAD_GATEWAY, "Пустой ответ сервиса сложности маршрута");
                }
                if (!id.equals(response.routeId()) || !typeDistance.equals(response.typeDistance())) {
                    throw new ApiException(HttpStatus.BAD_GATEWAY, "Ответ аналитики относится к другому маршруту или типу дистанции");
                }
                return new RouteLevelResponse(response.routeId(), response.level(), response.typeDistance());
            });
        } catch (TimeBudget.Exhausted exhausted) {
            throw new ApiException(HttpStatus.GATEWAY_TIMEOUT, exhausted.getMessage());
        } catch (RestClientException | OAuth2AuthorizationException failure) {
            String result = HttpFailures.result(failure);
            log.atWarn().addKeyValue("event", "route.level.unavailable")
                    .addKeyValue("outcome", result).log("Расчёт сложности недоступен");
            throw new ApiException(result.equals("timeout") ? HttpStatus.GATEWAY_TIMEOUT : HttpStatus.BAD_GATEWAY,
                    "Сервис сложности маршрута недоступен; причина: " + result);
        }
    }
}
