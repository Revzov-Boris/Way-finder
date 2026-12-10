package edu.rutmiit.demo.demorest;

import edu.rutmiit.demo.demorest.service.CityService;
import edu.rutmiit.demo.way_finder_contract.dto.CityRequest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {"management.server.port=0", "app.outbox.enabled=false", "spring.rabbitmq.port=1"})
@ActiveProfiles("session-auth")
@Testcontainers(disabledWithoutDocker = true)
class OutboxIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired CityService cities;
    @Autowired JdbcTemplate jdbc;

    @Test
    void cityAndEventCommitTogetherWithoutBroker() {
        var city = cities.create(new CityRequest("Outbox City", "Outbox Test Address", 3));
        var record = jdbc.queryForMap("""
                SELECT id, published_at, payload::jsonb->'metadata'->>'eventId' AS event_id
                FROM outbox_events WHERE payload::jsonb->'payload'->>'id' = ?
                """, city.getId().toString());
        assertThat(record.get("id").toString()).isEqualTo(record.get("event_id"));
        assertThat(record.get("published_at")).isNull();
        assertThat(cities.findById(city.getId()).getName()).isEqualTo("Outbox City");
    }

    @Test
    void failedOutboxInsertRollsBackCity() {
        // DDL uses a transaction because auto-commit is disabled in this service.
        transaction.executeWithoutResult(status -> jdbc.execute("""
                ALTER TABLE outbox_events ADD CONSTRAINT test_reject_outbox
                CHECK (payload NOT LIKE '%Rejected Outbox City%')
                """));
        try {
            assertThatThrownBy(() -> cities.create(new CityRequest("Rejected Outbox City", "Rollback Test Address", 3)))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM cities WHERE address = ?", Integer.class,
                    "Rollback Test Address")).isZero();
        } finally {
            transaction.executeWithoutResult(status ->
                    jdbc.execute("ALTER TABLE outbox_events DROP CONSTRAINT test_reject_outbox"));
        }
    }

    @Autowired org.springframework.transaction.support.TransactionTemplate transaction;
}
