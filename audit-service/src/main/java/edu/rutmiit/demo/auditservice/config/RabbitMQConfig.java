package edu.rutmiit.demo.auditservice.config;

import edu.rutmiit.demo.events.RoutingKeys;
import org.springframework.amqp.core.*;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    // Имена очередей — каждый consumer обычно заводит свои очереди, не общие с другими сервисами.
    // Имена начинаются с «q.» — принятое соглашение для RabbitMQ.
    public static final String AUDIT_QUEUE = RoutingKeys.AUDIT_QUEUE;
    public static final String AUDIT_DLQ = "q.audit.events.dlq";

    /**
     * Topic exchange — точка обмена, через которую проходят все доменные события.
     *
     * Topic exchange маршрутизирует сообщения по routing key:
     * - "book.created"  → попадёт в очередь с binding key "book.*"
     * - "author.deleted" → попадёт в очередь с binding key "#" (все события)
     *
     * durable=true: exchange выживает перезапуск RabbitMQ.
     */
    @Bean
    public TopicExchange eventsExchange() {
        return ExchangeBuilder
                .topicExchange(RoutingKeys.EXCHANGE)
                .durable(true)
                .build();
    }

    /**
     * Dead Letter Exchange — отдельный exchange для «мёртвых» сообщений.
     *
     * Сообщение попадает сюда, если:
     * - consumer выбросил исключение (и requeue=false),
     * - TTL сообщения истёк,
     * - очередь переполнена.
     *
     * Direct exchange: маршрутизация по точному совпадению routing key.
     */
    @Bean
    public DirectExchange deadLetterExchange() {
        return ExchangeBuilder
                .directExchange(RoutingKeys.EXCHANGE + ".dlx")
                .durable(true)
                .build();
    }

    /**
     * Основная очередь аудита — слушает все доменные события (binding key "#").
     *
     * При ошибке обработки сообщение перенаправляется в DLQ через:
     * - x-dead-letter-exchange — куда отправить,
     * - x-dead-letter-routing-key — с каким routing key.
     */
    @Bean
    public Queue auditQueue() {
        return QueueBuilder
                .durable(AUDIT_QUEUE)
                .deadLetterExchange(RoutingKeys.EXCHANGE + ".dlx")
                .deadLetterRoutingKey(AUDIT_DLQ)
                .build();
    }

    /**
     * Dead Letter Queue — очередь для сообщений, которые не удалось обработать.
     *
     * В промышленных системах DLQ мониторится: если в ней появились сообщения —
     * это инцидент, требующий расследования. Без DLQ «битые» сообщения просто теряются.
     */
    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder
                .durable(AUDIT_DLQ)
                .build();
    }

    /**
     * Привязка основной очереди к topic exchange.
     *
     * Binding key "#" означает «все сообщения» — audit-service фиксирует всё.
     *
     * В продакшене можно создать несколько очередей с разными binding key:
     * - q.audit.books с "book.*" — только события книг,
     * - q.notification.authors с "author.created" — уведомления при создании автора.
     */
    @Bean
    public Binding auditBinding(Queue auditQueue, TopicExchange eventsExchange) {
        return BindingBuilder
                .bind(auditQueue)
                .to(eventsExchange)
                .with(RoutingKeys.ALL_EVENTS);
    }

    /**
     * Привязка DLQ к dead letter exchange.
     */
    @Bean
    public Binding dlqBinding(Queue deadLetterQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder
                .bind(deadLetterQueue)
                .to(deadLetterExchange)
                .with(AUDIT_DLQ);
    }
}
