package edu.rutmiit.demo.auditservice;

import edu.rutmiit.demo.auditservice.listener.AuditEventListener;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties = {"management.server.port=0", "spring.rabbitmq.listener.simple.auto-startup=false"})
@Testcontainers(disabledWithoutDocker = true)
class AuditDeliveryIntegrationTest {
    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired AuditEventListener listener;
    @Autowired JdbcTemplate jdbc;

    @Test
    void concurrentDuplicateCommitsOneAuditRow() throws Exception {
        var id = UUID.randomUUID();
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { start.await(); listener.handleEvent(event(id, "demo-rest", "")); return null; });
            var second = executor.submit(() -> { start.await(); listener.handleEvent(event(id, "demo-rest", "")); return null; });
            start.countDown();
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
        }
        assertThat(inboxRows(id)).isOne();
        assertThat(auditRows(id)).isOne();
    }

    @Test
    void failedAuditInsertRollsBackInboxAndCanBeRetried() {
        var id = UUID.randomUUID();
        jdbc.execute("ALTER TABLE audit_entries ADD CONSTRAINT test_reject_audit CHECK (source <> 'rollback-test')");
        try {
            assertThatThrownBy(() -> listener.handleEvent(event(id, "rollback-test", "")))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(inboxRows(id)).isZero();
            assertThat(auditRows(id)).isZero();
        } finally {
            jdbc.execute("ALTER TABLE audit_entries DROP CONSTRAINT test_reject_audit");
        }
        listener.handleEvent(event(id, "rollback-test", ""));
        assertThat(inboxRows(id)).isOne();
        assertThat(auditRows(id)).isOne();
    }

    @Test
    void unknownOptionalFieldIsAccepted() {
        var id = UUID.randomUUID();
        listener.handleEvent(event(id, "demo-rest", ", \"optionalProducerField\": true"));
        assertThat(auditRows(id)).isOne();
    }

    @Test
    void malformedEnvelopeDoesNotClaimEventId() {
        var id = UUID.randomUUID();
        assertThatThrownBy(() -> listener.handleEvent(event(id, "", "")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(inboxRows(id)).isZero();
    }

    private int inboxRows(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM processed_messages WHERE event_id = ?", Integer.class, id);
    }

    private int auditRows(UUID id) {
        return jdbc.queryForObject("SELECT count(*) FROM audit_entries WHERE id = ?", Integer.class, id);
    }

    private static Message event(UUID id, String source, String extra) {
        var body = """
                {
                  "metadata": {"eventId":"%s","timestamp":"2026-01-01T10:00:00Z","source":"%s","eventType":"city.created"},
                  "eventVersion":"1.0",
                  "payload":{"id":42,"name":"Audit City","address":"Audit Address","timeZone":3%s}
                }
                """.formatted(id, source, extra);
        var properties = new MessageProperties();
        properties.setContentType("application/json");
        return new Message(body.getBytes(StandardCharsets.UTF_8), properties);
    }
}
