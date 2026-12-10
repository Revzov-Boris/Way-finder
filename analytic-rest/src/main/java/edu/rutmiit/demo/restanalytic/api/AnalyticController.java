package edu.rutmiit.demo.restanalytic.api;

import edu.rutmiit.demo.restanalytic.service.RouteLevelService;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.Map;

@RestController
@RequestMapping("/internal")
public class AnalyticController {
    private final RouteLevelService routeLevels;

    public AnalyticController(RouteLevelService routeLevels) {
        this.routeLevels = routeLevels;
    }

    /**
     Возвращает сложность по шкале от 1 до 10 включительно
     */
    @GetMapping("/level")
    @PreAuthorize("hasRole('SERVICE')") // Защита!
    public int levelOfRoute(@RequestBody RouteAnalyticReques request) {
        return routeLevels.calculateLevel(request.getTypeDistance());
    }

    @GetMapping("/routes/{id}/level")
    @PreAuthorize("hasRole('SERVICE')")
    public Map<String, Object> routeLevel(
            @PathVariable Long id,
            @RequestParam String typeDistance) {

        return routeLevels.routeLevel(id, typeDistance);
    }

    @GetMapping("/admin/status")
    @PreAuthorize("hasRole('OPERATOR')")
    public Map<String, String> status() {
        return Map.of("service", "way-finder-restanalytics", "status", "working");
    }

}
