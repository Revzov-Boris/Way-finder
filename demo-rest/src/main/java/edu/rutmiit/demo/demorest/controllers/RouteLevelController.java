package edu.rutmiit.demo.demorest.controllers;

import edu.rutmiit.demo.demorest.service.AnalyticsClient;
import edu.rutmiit.demo.demorest.service.RouteService;
import edu.rutmiit.demo.way_finder_contract.dto.RouteResponse;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@Profile("!session-auth")
@RequestMapping("/api/routs")
public class RouteLevelController {
    private final RouteService routes;
    private final AnalyticsClient analytics;

    public RouteLevelController(RouteService routes, AnalyticsClient analytics) {
        this.routes = routes;
        this.analytics = analytics;
    }

    @GetMapping("/{id}/level")
    @PreAuthorize("hasAnyRole('USER', 'ADMIN')")
    public ResponseEntity<Map<String, Object>> level(@PathVariable Long id) {
        // If the route is unknown, do not call the downstream service.
        RouteResponse route = routes.findById(id);
        return ResponseEntity.ok(analytics.routeLevel(id, route.getTypeDistance()));
    }
}
