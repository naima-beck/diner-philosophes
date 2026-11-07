package com.projet.monitor.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@Component
public class PhilosopherEventsListener {

    private static final Logger log = LoggerFactory.getLogger(PhilosopherEventsListener.class);

    @KafkaListener(
        topics = KafkaTopicsConfig.TOPIC_PHILOSOPHER_EVENTS,
        groupId = "${spring.kafka.consumer.group-id:monitor-service-group}"
    )
    public void onPhilosopherEvent(
            @Payload String payload,
            @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String philoIdKey,
            @Header(KafkaHeaders.RECEIVED_PARTITION) int partition,
            @Header(KafkaHeaders.OFFSET) long offset) {

        log.info("[monitor-service] Event reçu sur partition {} (offset={}) pour philoId={}: {}", 
                partition, offset, philoIdKey, payload);
    }
}