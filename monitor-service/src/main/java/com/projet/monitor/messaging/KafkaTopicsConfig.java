package com.projet.monitor.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicsConfig {

    public static final String TOPIC_PHILOSOPHER_EVENTS = "philosopher-events";
    public static final String TOPIC_PHILOSOPHER_COMMANDS = "philosopher-commands";

    @Bean
    public NewTopic philosopherEventsTopic() {
        return TopicBuilder.name(TOPIC_PHILOSOPHER_EVENTS)
                .partitions(3)
                .replicas(1)
                .build();
    }

    // Préparation pour la suite (non urgent pour l'instant)
    @Bean
    public NewTopic philosopherCommandsTopic() {
        return TopicBuilder.name(TOPIC_PHILOSOPHER_COMMANDS)
                .partitions(1)
                .replicas(1)
                .build();
    }
}