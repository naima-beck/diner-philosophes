package com.projet.monitor.messaging;

import com.projet.monitor.service.MonitorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/** Relève le courrier du topic "philosopher-events" et le confie au MonitorService. */
@Component
public class PhilosopherEventsListener {

    private static final Logger log = LoggerFactory.getLogger(PhilosopherEventsListener.class);

    private final MonitorService monitorService;

    public PhilosopherEventsListener(MonitorService monitorService) {
        this.monitorService = monitorService;
    }

    @KafkaListener(
            topics = KafkaTopicsConfig.TOPIC_PHILOSOPHER_EVENTS,
            groupId = "${spring.kafka.consumer.group-id:monitor-service-group}"
    )
    public void onPhilosopherEvent(
            @Payload String payload,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String philoIdKey,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset) {

        log.debug("Kafka : partition={} offset={} key={}", partition, offset, philoIdKey);
        monitorService.onEventJson(payload);
    }
}
