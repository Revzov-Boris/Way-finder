package edu.rutmiit.demo.demorest.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.springframework.security.oauth2.client.web.client.RequestAttributeClientRegistrationIdResolver.clientRegistrationId;
import static org.springframework.security.oauth2.client.web.client.RequestAttributePrincipalResolver.principal;

@Service
@Profile("!session-auth")
public class AnalyticsClient {
    private static final Logger log = LoggerFactory.getLogger(AnalyticsClient.class);
    private final RestClient analyticsRestClient;

    public AnalyticsClient(RestClient analyticsRestClient) {
        this.analyticsRestClient = analyticsRestClient;
    }

    public Map<String, Object> routeLevel(Long id, String typeDistance) {
        log.info("Calling analytic-rest routeId={}", id);
        return analyticsRestClient.get()
                .uri(uri -> uri.path("/internal/routes/{id}/level")
                        .queryParam("typeDistance", typeDistance).build(id))
                .attributes(clientRegistrationId("analytics"))
                .attributes(principal("demo-rest"))
                .retrieve().body(Map.class);
    }
}
