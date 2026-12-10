package edu.rutmiit.demo.auditservice.storage;

import edu.rutmiit.demo.auditservice.models.AuditEntry;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Component
public class AuditStorage {
    private final JdbcTemplate jdbc;

    public AuditStorage(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean claim(UUID eventId, Instant now) {
        return jdbc.update("""
                INSERT INTO processed_messages(event_id, processed_at)
                VALUES (?, ?) ON CONFLICT (event_id) DO NOTHING
                """, eventId, Timestamp.from(now)) == 1;
    }

    public void save(AuditEntry entry, String subject, String requestId, String traceId, String payload) {
        jdbc.update("""
                INSERT INTO audit_entries(id, event_type, source, subject, request_id, source_trace_id,
                    event_timestamp, received_at, description, payload)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, UUID.fromString(entry.eventId()), entry.eventType(), entry.source(), subject, requestId, traceId,
                Timestamp.from(entry.eventTimestamp()), Timestamp.from(entry.receivedAt()), entry.description(), payload);
    }

    public List<AuditEntry> findLatest(int limit) {
        return jdbc.query("""
                SELECT sequence_number, id, event_type, source, event_timestamp, received_at, description
                FROM audit_entries ORDER BY sequence_number DESC LIMIT ?
                """, (row, index) -> new AuditEntry(row.getLong("sequence_number"), row.getString("id"),
                row.getString("event_type"), row.getString("source"), row.getTimestamp("event_timestamp").toInstant(),
                row.getTimestamp("received_at").toInstant(), row.getString("description")), Math.max(0, limit));
    }

    public long count() {
        return jdbc.queryForObject("SELECT count(*) FROM audit_entries", Long.class);
    }
}
