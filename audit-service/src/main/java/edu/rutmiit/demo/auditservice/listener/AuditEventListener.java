package edu.rutmiit.demo.auditservice.listener;

import edu.rutmiit.demo.auditservice.models.AuditEntry;
import edu.rutmiit.demo.auditservice.storage.AuditStorage;
import edu.rutmiit.demo.events.*;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.time.Instant;

@Component
public class AuditEventListener {
    private static final Logger log = LoggerFactory.getLogger(AuditEventListener.class);

    private final AuditStorage auditStorage;
    private final JsonMapper jsonMapper;

    private final MeterRegistry meters;

    public AuditEventListener(AuditStorage auditStorage, JsonMapper jsonMapper, MeterRegistry meters) {
        this.auditStorage = auditStorage;
        this.jsonMapper = jsonMapper;
        this.meters = meters;
    }

    @Transactional
    @RabbitListener(queues = RoutingKeys.AUDIT_QUEUE)
    public void handleEvent(Message message) {
        meters.counter("ways.audit.attempts").increment();
        if (!"application/json".equals(message.getMessageProperties().getContentType())
                || message.getBody().length > 65536) {
            throw new IllegalArgumentException("Ожидается JSON до 64 КиБ");
        }
        JsonNode root = jsonMapper.readTree(message.getBody());
        EventMetadata metadata = jsonMapper.treeToValue(root.required("metadata"), EventMetadata.class);
        JsonNode payload = root.required("payload");
        UUID eventId = UUID.fromString(metadata.eventId());
        if (metadata.timestamp() == null || metadata.source() == null || metadata.source().isBlank()
                || metadata.eventType() == null || metadata.eventType().isBlank() || !payload.isObject()) {
            throw new IllegalArgumentException("Некорректный конверт события");
        }
        String subject = null;
        if (RoutingKeys.CITY_CREATED.equals(metadata.eventType())) {
            String version = root.path("eventVersion").asString("1.0");
            CityEvent.Created city = jsonMapper.treeToValue(payload, CityEvent.Created.class);
            if (!"1.0".equals(version) || city.id() == null || city.id() < 1 || city.name() == null
                    || city.name().isBlank() || city.address() == null || city.address().isBlank()
                    || city.timeZone() == null || city.timeZone() < -12 || city.timeZone() > 14) {
                throw new IllegalArgumentException("Некорректное событие city.created");
            }
            subject = "city/" + city.id();
        }
        String requestId = root.path("requestId").asString(null);
        String traceId = root.path("sourceTraceId").asString(null);
        String traceparent = root.path("traceparent").asString(null);
        Instant now = Instant.now();
        boolean duplicate = !auditStorage.claim(eventId, now);
        if (!duplicate) {
            var entry = new AuditEntry(0, metadata.eventId(), metadata.eventType(), metadata.source(),
                    metadata.timestamp(), now, buildDescription(metadata.eventType(), payload));
            auditStorage.save(entry, subject, requestId, traceId, new String(message.getBody(), StandardCharsets.UTF_8));
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                meters.counter("ways.audit.events", "result", duplicate ? "duplicate" : "processed").increment();
                log.atInfo().addKeyValue("event", duplicate ? "audit.duplicate" : "audit.committed")
                        .addKeyValue("eventId", eventId).addKeyValue("sourceRequestId", requestId)
                        .addKeyValue("sourceTraceId", traceId).addKeyValue("sourceTraceparent", traceparent)
                        .log("Обработка события завершена");
            }
        });
    }

    /**
     * Формирует человекочитаемое описание события для аудит-лога.
     *
     * Десериализует payload в конкретный тип на основе eventType,
     * затем формирует описание через pattern matching по sealed interface.
     */
    private String buildDescription(String eventType, JsonNode payloadNode) {
        return switch (eventType) {
            case "city.created" -> {
                CityEvent.Created e = jsonMapper.treeToValue(payloadNode, CityEvent.Created.class);
                yield String.format("Создан город «%s» (ID: %s), адрес: %s",
                        e.name(), e.id(), e.address());
            }
            case RoutingKeys.CITY_PATCHUPDATED -> {
                CityEvent.Patchupdated e = jsonMapper.treeToValue(payloadNode, CityEvent.Patchupdated.class);
                yield String.format("Частично обновлён город «%s» (ID: %s), адрес: %s",
                        e.name(), e.id(), e.address());
            }
            case RoutingKeys.CITY_DELETED -> {
                CityEvent.Deleted e = jsonMapper.treeToValue(payloadNode, CityEvent.Deleted.class);
                yield String.format("Удалён город «%s» (ID: %s), адрес: %s",
                        e.name(), e.id(), e.address());
            }
            case "halt.created" -> {
                HaltEvent.Created e = jsonMapper.treeToValue(payloadNode, HaltEvent.Created.class);
                yield String.format("Создана остановка с ID=%s (на маршруте %s на время %s)",
                        e.id(), e.routeId(), e.date());
            }
            case "halt.patchupdated" -> {
                HaltEvent.PatchUpdated e = jsonMapper.treeToValue(payloadNode, HaltEvent.PatchUpdated.class);
                yield String.format("Обновлёна остановка ID=%s",
                        e.id());
            }
            case RoutingKeys.HALT_DELETED -> {
                HaltEvent.Deleted e = jsonMapper.treeToValue(payloadNode, HaltEvent.Deleted.class);
                yield String.format("Удалена остановка ID=%s",
                        e.id());
            }
            case "route.created" -> {
                RouteEvent.Created e = jsonMapper.treeToValue(payloadNode, RouteEvent.Created.class);
                yield String.format("Создан маршрут типа %s (ID=%d)",
                        e.typeTransport(), e.id());
            }
            case "route.updated" -> {
                RouteEvent.Created e = jsonMapper.treeToValue(payloadNode, RouteEvent.Created.class);
                yield String.format("Обновлён маршрут (ID=%d)", e.id());
            }
            case "route.patchupdated" -> {
                RouteEvent.PatchUpdated e = jsonMapper.treeToValue(payloadNode, RouteEvent.PatchUpdated.class);
                yield String.format("Частично обновлён маршрут ID=%d", e.id());
            }
            case "route.deleted" -> {
                RouteEvent.Deleted e = jsonMapper.treeToValue(payloadNode, RouteEvent.Deleted.class);
                yield String.format("Удалён маршрут ID=%d", e.id());
            }
            case "route.enriched" -> {
                RouteEvent.Enriched e = jsonMapper.treeToValue(payloadNode, RouteEvent.Enriched.class);
                yield String.format("Проанализирован маршрут ID=%d: время в пути = %s мин, шанс отмены рейса = %s, сложность=%s/10",
                        e.id(), e.timeInWay(), e.chanceOfCancellation(), e.difficultyLevel());
            }
            default -> "Неизвестное событие: " + eventType;
        };
    }

}
