package edu.rutmiit.demo.restanalytic.api;

import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Map;

@RestController
@RequestMapping("/internal")
public class AnalyticController {

    /**
     Возвращает сложность по шкале от 1 до 10 включительно
     */
    @GetMapping("/level")
    @PreAuthorize("hasRole('SERVICE')") // Защита!
    public int levelOfRoute(@RequestBody RouteAnalyticReques request) {
        return calculateLevel(request.getTypeDistance());
    }

    @GetMapping("/routes/{id}/level")
    @PreAuthorize("hasRole('SERVICE')")
    public Map<String, Object> routeLevel(
            @PathVariable Long id,
            @RequestParam String typeDistance) {

        return Map.of(
                "routeId", id,
                "level", calculateLevel(typeDistance),
                "typeDistance", typeDistance
        );
    }

    @GetMapping("/admin/status")
    @PreAuthorize("hasRole('OPERATOR')")
    public Map<String, String> status() {
        return Map.of("service", "way-finder-restanalytics", "status", "working");
    }

    private int calculateLevel(String typeDistance) {
        return switch (typeDistance.toLowerCase(java.util.Locale.ROOT)) {
            case "пригородный" -> 1;
            case "международный" -> 8;
            default -> 5;
        };
    }
}
