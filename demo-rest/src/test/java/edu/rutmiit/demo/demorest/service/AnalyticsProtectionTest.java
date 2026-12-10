package edu.rutmiit.demo.demorest.service;

import edu.rutmiit.demo.demorest.controllers.RouteLevelResponse;
import edu.rutmiit.demo.demorest.config.ResilienceSettings;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.http.HttpStatus;

import java.net.http.HttpTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

class AnalyticsProtectionTest {
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private static final long ROUTE_ID = 42L;
    private static final String TYPE_DISTANCE = "Local";

    private AnalyticsProtection protection(int capacity, int permits) {
        var settings = AnalyticsRetryTest.settings(Duration.ZERO);
        var retry = new AnalyticsRetry(settings, registry, System::nanoTime,
                new RetryDelay(settings, Clock.systemUTC(), () -> 0.5));
        return new AnalyticsProtection(retry, new ResilienceSettings(10, 5, 50,
                Duration.ofSeconds(10), 2, capacity, permits, Duration.ofHours(1)), registry);
    }

    private RouteLevelResponse success() { return new RouteLevelResponse(ROUTE_ID, 5, TYPE_DISTANCE); }

    @Test
    void opensAfterFiveLogicalFailuresAndDoesNotCallDependencyWhileOpen() {
        var guard = protection(4, 100);
        var attempts = new AtomicInteger();
        for (int i = 0; i < 5; i++) {
            var response = guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> {
                attempts.incrementAndGet();
                throw new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE);
            });
            assertThat(response.degraded()).isTrue();
            assertThat(response.reason()).isEqualTo("DEPENDENCY_UNAVAILABLE");
        }
        assertThat(attempts).hasValue(10);
        assertThat(guard.breaker().getMetrics().getNumberOfFailedCalls()).isEqualTo(5);
        assertThat(guard.breaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);
        var blocked = guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> { attempts.incrementAndGet(); return success(); });
        assertThat(blocked.reason()).isEqualTo("CIRCUIT_OPEN");
        assertThat(blocked.level()).isNull();
        assertThat(attempts).hasValue(10);
        assertThat(registry.get("demo.route.level.breaker.state").tag("state", "open").gauge().value()).isOne();
    }

    @Test
    void twoSuccessfulProbesCloseBreakerAndNormalResultsAreNotDegraded() {
        var guard = protection(4, 100);
        guard.breaker().transitionToOpenState();
        guard.breaker().transitionToHalfOpenState();
        assertThat(guard.execute(ROUTE_ID, TYPE_DISTANCE, this::success).degraded()).isFalse();
        assertThat(guard.breaker().getState()).isEqualTo(CircuitBreaker.State.HALF_OPEN);
        assertThat(guard.execute(ROUTE_ID, TYPE_DISTANCE, this::success).degraded()).isFalse();
        assertThat(guard.breaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void failedProbeReopensBreakerAfterProbeSample() {
        var guard = protection(4, 100);
        guard.breaker().transitionToOpenState();
        guard.breaker().transitionToHalfOpenState();
        guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> { throw new HttpServerErrorException(HttpStatus.SERVICE_UNAVAILABLE); });
        guard.execute(ROUTE_ID, TYPE_DISTANCE, this::success);
        assertThat(guard.breaker().getState()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @ParameterizedTest
    @ValueSource(ints = {400, 401, 403, 404, 409, 422})
    void requestErrorsAreNotSuccessfulFallbacksOrBreakerFailures(int status) {
        var guard = protection(4, 100);
        for (int i = 0; i < 6; i++) {
            assertThatThrownBy(() -> guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> {
                throw new HttpClientErrorException(HttpStatus.valueOf(status));
            })).isInstanceOf(HttpClientErrorException.class);
        }
        assertThat(guard.breaker().getMetrics().getNumberOfBufferedCalls()).isZero();
        assertThat(guard.breaker().getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(registry.get("demo.route.level.results").tag("outcome", "success").counter().count()).isZero();
    }

    @Test
    void saturationRejectsLocallyReleasesSlotsAndDoesNotPoisonBreaker() throws Exception {
        var guard = protection(2, 100);
        var entered = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            java.util.concurrent.Callable<RouteLevelResponse> task = () -> guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> {
                entered.countDown();
                try {
                    if (!release.await(2, TimeUnit.SECONDS)) { throw new IllegalStateException("test release timed out"); }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                return success();
            });
            var a = pool.submit(task);
            var b = pool.submit(task);
            try {
                assertThat(entered.await(1, TimeUnit.SECONDS)).isTrue();
                var rejected = guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> { throw new AssertionError("network must not run"); });
                assertThat(rejected.reason()).isEqualTo("CAPACITY_LIMIT");
                assertThat(guard.bulkhead().getMetrics().getAvailableConcurrentCalls()).isZero();
                assertThat(guard.breaker().getMetrics().getNumberOfFailedCalls()).isZero();
            } finally { release.countDown(); }
            assertThat(a.get(2, TimeUnit.SECONDS).degraded()).isFalse();
            assertThat(b.get(2, TimeUnit.SECONDS).degraded()).isFalse();
        }
        assertThat(guard.bulkhead().getMetrics().getAvailableConcurrentCalls()).isEqualTo(2);
        assertThat(guard.execute(ROUTE_ID, TYPE_DISTANCE, this::success).degraded()).isFalse();
    }

    @Test
    void rateRejectionDoesNotUseBulkheadOrRetryAndIsMeasured() {
        var guard = protection(2, 2);
        guard.execute(ROUTE_ID, TYPE_DISTANCE, this::success);
        guard.execute(ROUTE_ID, TYPE_DISTANCE, this::success);
        var result = guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> { throw new AssertionError("network must not run"); });
        assertThat(result.reason()).isEqualTo("RATE_LIMIT");
        assertThat(guard.bulkhead().getMetrics().getAvailableConcurrentCalls()).isEqualTo(2);
        assertThat(guard.breaker().getMetrics().getNumberOfBufferedCalls()).isEqualTo(2);
        assertThat(registry.get("demo.route.level.results").tag("outcome", "RATE_LIMIT").counter().count()).isOne();
        assertThat(registry.get("demo.route.level.retries").counter().count()).isZero();
    }

    @Test
    void timeoutHasStableReasonAndDoesNotInventRecommendations() {
        var guard = protection(4, 100);
        var result = guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> {
            throw new ResourceAccessException("read", new HttpTimeoutException("timed out"));
        });
        assertThat(result.routeId()).isEqualTo(ROUTE_ID);
        assertThat(result.degraded()).isTrue();
        assertThat(result.reason()).isEqualTo("DEPENDENCY_TIMEOUT");
        assertThat(result.level()).isNull();
    }

    @Test
    void deterministicApplicationDefectIsNotHiddenByFallback() {
        var guard = protection(4, 100);
        assertThatThrownBy(() -> guard.execute(ROUTE_ID, TYPE_DISTANCE, () -> { throw new IllegalArgumentException("bug"); }))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(guard.breaker().getMetrics().getNumberOfBufferedCalls()).isZero();
    }
}
