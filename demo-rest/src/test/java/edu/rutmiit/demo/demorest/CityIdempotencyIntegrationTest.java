package edu.rutmiit.demo.demorest;

import edu.rutmiit.demo.demorest.exception.ApiException;
import edu.rutmiit.demo.way_finder_contract.dto.CityRequest;
import edu.rutmiit.demo.demorest.service.IdempotentCityService;
import edu.rutmiit.demo.demorest.events.CityEventPublisher;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {"management.server.port=0", "spring.rabbitmq.port=1"})
@ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker = true)
class CityIdempotencyIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired IdempotentCityService service;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean CityEventPublisher publisher;
    @Autowired PlatformTransactionManager transactions;

    @Test
    void sameKeyReplaysSameSnapshotWithoutCreatingAnotherAuthor() {
        UUID key = UUID.randomUUID();
        String name = "Replay " + key;
        var first = service.create("editor", key, city(name));
        var repeat = service.create("editor", key, city(" " + name + " "));
        assertThat(first.replayed()).isFalse();
        assertThat(repeat.replayed()).isTrue();
        assertThat(repeat.city()).usingRecursiveComparison().isEqualTo(first.city());
        assertThat(countCities(name)).isEqualTo(1);
        jdbc.update("update cities set name = 'Renamed' where id = ?", first.city().getId());
        assertThat(service.create("editor", key, city(name)).city()).usingRecursiveComparison().isEqualTo(first.city());
    }

    @Test
    void changedPayloadIsRejectedWithoutAnotherEffect() {
        UUID key = UUID.randomUUID();
        service.create("editor", key, city("First " + key));
        assertThatThrownBy(() -> service.create("editor", key, city("Second " + key)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT));
        assertThat(countCities("Second " + key)).isZero();
    }

    @Test
    void sameKeyFromDifferentPrincipalsDoesNotLeakAnotherResult() {
        UUID key = UUID.randomUUID();
        var first = service.create("editor-a", key, city("Scoped " + key));
        var second = service.create("editor-b", key, new CityRequest("Scoped " + key, "Other address " + key, 3));
        assertThat(second.replayed()).isFalse();
        assertThat(second.city().getId()).isNotEqualTo(first.city().getId());
    }

    @Test
    void expiredKeyIsNotSilentlyReused() {
        UUID key = UUID.randomUUID();
        String name = "Expired " + key;
        service.create("editor", key, city(name));
        new TransactionTemplate(transactions).executeWithoutResult(status ->
                jdbc.update("update city_idempotency set expires_at = clock_timestamp() - interval '1 second' where operation_key = ?", key));
        assertThatThrownBy(() -> service.create("editor", key, city(name)))
                .isInstanceOfSatisfying(ApiException.class, e -> assertThat(e.getStatus()).isEqualTo(HttpStatus.GONE));
        assertThat(countCities(name)).isEqualTo(1);
    }

    @Test
    void outerRollbackRemovesBothEffectAndKey() {
        UUID key = UUID.randomUUID();
        String name = "Rollback " + key;
        assertThatThrownBy(() -> new TransactionTemplate(transactions).execute(status -> {
            service.create("editor", key, city(name));
            throw new IllegalStateException("Отказ до фиксации");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(countCities(name)).isZero();
        assertThat(countKeys(key)).isZero();
        org.mockito.Mockito.verifyNoInteractions(publisher);
        assertThat(service.create("editor", key, city(name)).replayed()).isFalse();
    }

    @Test
    void databaseErrorDoesNotLeaveAClaimedKey() {
        UUID key = UUID.randomUUID();
        assertThatThrownBy(() -> service.create("editor", key, new CityRequest("Too long", "x".repeat(256), 3)))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(countKeys(key)).isZero();
        assertThat(service.create("editor", key, city("Corrected " + key)).replayed()).isFalse();
    }

    @Test
    void differentKeysRepresentTwoIntentionsEvenWithTheSameName() {
        String name = "Two intentions " + UUID.randomUUID();
        var first = service.create("editor", UUID.randomUUID(), city(name));
        var second = service.create("editor", UUID.randomUUID(), new CityRequest(name, "Alternate " + name, 3));
        assertThat(second.city().getId()).isNotEqualTo(first.city().getId());
        assertThat(countCities(name)).isEqualTo(2);
    }

    @Test
    void waitingForConcurrentOwnerIsBoundedAndDoesNotApplyAnotherEffect() throws Exception {
        UUID key = UUID.randomUUID();
        String name = "Lock owner " + key;
        var claimed = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newSingleThreadExecutor()) {
            var owner = pool.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                var result = service.create("editor", key, city(name));
                claimed.countDown();
                try {
                    if (!release.await(8, TimeUnit.SECONDS)) { throw new IllegalStateException("Тест не освободил владельца"); }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                return result;
            }));
            try {
                assertThat(claimed.await(5, TimeUnit.SECONDS)).isTrue();
                assertThatThrownBy(() -> service.create("editor", key, city(name)))
                        .isInstanceOfSatisfying(ApiException.class,
                                error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.CONFLICT));
            } finally {
                release.countDown();
            }
            assertThat(owner.get(5, TimeUnit.SECONDS).replayed()).isFalse();
            assertThat(countCities(name)).isEqualTo(1);
            assertThat(countKeys(key)).isEqualTo(1);
        }
    }

    @Test
    void concurrentDuplicatesCommitOneEffect() throws Exception {
        UUID key = UUID.randomUUID();
        String name = "Concurrent " + key;
        var start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(() -> { start.await(); return service.create("editor", key, city(name)); });
            var second = pool.submit(() -> { start.await(); return service.create("editor", key, city(name)); });
            start.countDown();
            var a = first.get(8, TimeUnit.SECONDS);
            var b = second.get(8, TimeUnit.SECONDS);
            assertThat(a.city()).usingRecursiveComparison().isEqualTo(b.city());
            assertThat(a.replayed()).isNotEqualTo(b.replayed());
            assertThat(countCities(name)).isEqualTo(1);
            assertThat(countKeys(key)).isEqualTo(1);
        }
    }

    private CityRequest city(String name) {
        return new CityRequest(name, "Address " + name.trim(), 3);
    }

    int countCities(String name) {
        return jdbc.queryForObject("select count(*) from cities where name = ?", Integer.class, name);
    }

    @Test
    void missingPrincipalIsRejectedBeforeAnyEffect() {
        String name="Missing subject " + UUID.randomUUID();
        for (String principal : new String[]{null, "", " "}) {
            assertThatThrownBy(() -> service.create(principal, UUID.randomUUID(), city(name)))
                    .isInstanceOfSatisfying(ApiException.class, failure ->
                            assertThat(failure.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED));
        }
        assertThat(countCities(name)).isZero();
    }

    int countKeys(UUID key) {
        return jdbc.queryForObject("select count(*) from city_idempotency where operation_key = ?", Integer.class, key);
    }
}
