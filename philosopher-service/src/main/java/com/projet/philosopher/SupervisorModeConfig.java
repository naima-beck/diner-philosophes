package com.projet.philosopher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projet.philosopher.protocol.KafkaProtocolEvents;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;

@Configuration
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.SUPERVISOR)
public class SupervisorModeConfig {

    @Bean(destroyMethod = "close")
    public KafkaProtocolEvents supervisorKafkaProtocolEvents(
            @Value("${philo.id:1}") int philoId,
            KafkaTemplate<String, String> kafka,
            ObjectMapper mapper) {
        return new KafkaProtocolEvents(philoId, kafka, mapper);
    }
}