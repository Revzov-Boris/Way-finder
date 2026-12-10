package edu.rutmiit.demo.restanalytic.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class RouteLevelService {
    private static final Logger log = LoggerFactory.getLogger(RouteLevelService.class);
    private final DiagnosticMode diagnostics;
    private final MeterRegistry registry;
    private final AtomicInteger active = new AtomicInteger();
    private final Map<String, Counter> requests;
    private final Map<String, Timer> durations;

    public RouteLevelService(DiagnosticMode diagnostics, MeterRegistry registry) {
        this.diagnostics = diagnostics;
        this.registry = registry;
        requests = Map.of(
                "success", registry.counter("route.level.requests", "result", "success"),
                "failure", registry.counter("route.level.requests", "result", "failure"));
        durations = Map.of("success", timer("success"), "failure", timer("failure"));
        Gauge.builder("route.level.active", active, AtomicInteger::get)
                .description("Currently executing route level calculations")
                .register(registry);
    }

    private Timer timer(String result) {
        return Timer.builder("route.level.processing")
                .description("Route level calculation time, excluding HTTP and authentication")
                .tag("result", result)
                .serviceLevelObjectives(Duration.ofMillis(500), Duration.ofSeconds(1))
                .publishPercentileHistogram()
                .register(registry);
    }

    public Map<String, Object> routeLevel(Long id, String typeDistance) {
        active.incrementAndGet();
        Timer.Sample sample = Timer.start(registry);
        String result = "failure";
        try {
            diagnostics.beforeCall();
            Map<String, Object> response = Map.of(
                    "routeId", id, "level", calculateLevel(typeDistance), "typeDistance", typeDistance);
            result = "success";
            log.atInfo().addKeyValue("event", "route.level.completed")
                    .addKeyValue("routeId", id).addKeyValue("outcome", result).log("Route level calculated");
            return response;
        } catch (RuntimeException failure) {
            log.atWarn().addKeyValue("event", "route.level.failed")
                    .addKeyValue("routeId", id).addKeyValue("outcome", result)
                    .addKeyValue("failureType", failure.getClass().getSimpleName())
                    .log("Route level calculation failed");
            throw failure;
        } finally {
            sample.stop(durations.get(result));
            requests.get(result).increment();
            active.decrementAndGet();
        }
    }

    public int calculateLevel(String typeDistance) {
        return switch (typeDistance.toLowerCase(java.util.Locale.ROOT)) {
            case "пригородный" -> 1;
            case "международный" -> 8;
            default -> 5;
        };
    }
}
