package edu.rutmiit.demo.demorest.events;

import edu.rutmiit.demo.demorest.entities.OutboxEventEntity;
import edu.rutmiit.demo.demorest.repositories.OutboxEventRepository;
import edu.rutmiit.demo.events.CityEvent;
import io.micrometer.tracing.Tracer;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import java.util.UUID;
import edu.rutmiit.demo.events.EventEnvelope;
import edu.rutmiit.demo.events.RoutingKeys;
import edu.rutmiit.demo.way_finder_contract.dto.CityResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/**
 Публикация доменных событий авторов в RabbitMQ.
  */
@Component
public class CityEventPublisher {
    private static final Logger log = LoggerFactory.getLogger(CityEventPublisher.class);
    private static final String SOURCE = "demo-rest";

    private final RabbitTemplate rabbitTemplate;
    private final OutboxEventRepository outbox;
    private final JsonMapper json;
    private final ObjectProvider<Tracer> tracer;

    public CityEventPublisher(RabbitTemplate rabbitTemplate, OutboxEventRepository outbox, JsonMapper json,
                              ObjectProvider<Tracer> tracer) {
        this.rabbitTemplate = rabbitTemplate;
        this.outbox = outbox;
        this.json = json;
        this.tracer = tracer;
    }

    /**
     * Публикует событие «город создан».
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishCreated(CityResponse city) {
        var event = new CityEvent.Created(
                city.getId(),
                city.getName(),
                city.getAddress(),
                city.getTimeZone()
        );
        var envelope = EventEnvelope.wrap(event, SOURCE, RoutingKeys.CITY_CREATED);
        var metadata = envelope.metadata();
        var payload = json.createObjectNode();
        payload.set("metadata", json.valueToTree(metadata));
        payload.set("payload", json.valueToTree(event));
        payload.put("eventVersion", "1.0");
        payload.put("requestId", MDC.get("requestId"));
        var currentTracer = tracer.getIfAvailable();
        var span = currentTracer == null ? null : currentTracer.currentSpan();
        if (span != null) {
            var context = span.context();
            payload.put("sourceTraceId", context.traceId());
            payload.put("traceparent", "00-%s-%s-%s".formatted(context.traceId(), context.spanId(),
                    Boolean.TRUE.equals(context.sampled()) ? "01" : "00"));
        }
        outbox.save(new OutboxEventEntity(UUID.fromString(metadata.eventId()), metadata.eventType(),
                RoutingKeys.CITY_CREATED, json.writeValueAsString(payload), metadata.timestamp()));
    }


    public void publishPatchupdated(CityResponse city) {
        var event = new CityEvent.Created(
                city.getId(),
                city.getName(),
                city.getAddress(),
                city.getTimeZone()
        );
        send(RoutingKeys.CITY_PATCHUPDATED, event);
    }


    public void publishDeleted(CityResponse city) {
        var event = new CityEvent.Created(
                city.getId(),
                city.getName(),
                city.getAddress(),
                city.getTimeZone()
        );
        send(RoutingKeys.CITY_DELETED, event);
    }


    private void send(String routingKey, CityEvent event) {
        try {
            EventEnvelope<CityEvent> envelope = EventEnvelope.wrap(event, SOURCE, routingKey);
            rabbitTemplate.convertAndSend(RoutingKeys.EXCHANGE, routingKey, envelope);
            log.info("Событие отправлено: {} [eventId={}]", routingKey, envelope.metadata().eventId());
        } catch (Exception e) {
            log.error("Не удалось отправить событие {}: {}", routingKey, e.getMessage());
        }
    }
}
