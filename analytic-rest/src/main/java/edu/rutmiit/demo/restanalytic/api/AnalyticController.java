package edu.rutmiit.demo.restanalytic.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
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
        int level;
        if (request.getTypeDistance().equals("пригородный")) {
            level = 1;
        } else if (request.getTypeDistance().equals("международный")) {
            level = 8;
        } else {
            level = 5;
        }
        return level;
    }

    @GetMapping("/admin/status")
    @PreAuthorize("hasRole('OPERATOR')")
    public Map<String, String> status() {
        return Map.of("service", "way-finder-restanalytics", "status", "working");
    }
}
