package com.projet.philosopher;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projet.philosopher.protocol.KafkaProtocolEvents;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;

/** Beans communs aux modes supervisor (§2, naïf) et supervisor-lock (§3.1, §3.2). */
@Configuration
@ConditionalOnExpression(PhilosopherMode.SUPERVISOR_MODES)
public class SupervisorModeConfig {

    @Bean(destroyMethod = "close")
    public KafkaProtocolEvents supervisorKafkaProtocolEvents(
            @Value("${philo.id:1}") int philoId,
            KafkaTemplate<String, String> kafka,
            ObjectMapper mapper) {
        return new KafkaProtocolEvents(philoId, kafka, mapper);
    }

    @Bean
    public SupervisorClient supervisorClient(
            @Value("${supervisor.url:http://supervisor-service:8090}") String supervisorUrl,
            @Value("${philo.id:1}") int philoId) {
        return new HttpSupervisorClient(supervisorUrl, philoId);
    }
}
