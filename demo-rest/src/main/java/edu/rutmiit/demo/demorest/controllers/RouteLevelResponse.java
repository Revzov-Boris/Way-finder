package edu.rutmiit.demo.demorest.controllers;

public record RouteLevelResponse(Long routeId, Integer level, String typeDistance,
                                 boolean degraded, String reason) {
    public RouteLevelResponse(Long routeId, Integer level, String typeDistance) {
        this(routeId, level, typeDistance, false, null);
    }
}
