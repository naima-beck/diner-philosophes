package com.projet.philosopher.protocol;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * FLAG : tout le protocole à jetons est absent tant que philosopher.protocol.enabled n'est pas "true"
 * (variable d'environnement PHILOSOPHER_PROTOCOL_ENABLED=true). Même principe que monitor.fake-philosophers.enabled.
 * Variables lues (CONTRACT.md section 1) : PHILO_ID, PHILO_COUNT, PEERS_URL_TEMPLATE.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "philosopher.protocol.enabled", havingValue = "true")
public class TokenProtocolConfig {

    private static final Logger log = LoggerFactory.getLogger(TokenProtocolConfig.class);
    private static final String DEFAULT_PEERS = "http://philosopher-{index}:8081";

    @Bean
    HttpProtocolPeers httpProtocolPeers(ObjectMapper mapper,
                                        @Value("${philo.id:1}") int philoId,
                                        @Value("${philo.count:5}") int count,
                                        @Value("${peers.url.template:}") String template) {
        return new HttpProtocolPeers(philoId, count, template.isBlank() ? DEFAULT_PEERS : template, mapper);
    }

    @Bean
    KafkaProtocolEvents kafkaProtocolEvents(KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                                            @Value("${philo.id:1}") int philoId) {
        return new KafkaProtocolEvents(philoId, kafka, mapper);
    }

    @Bean
    TokenProtocol tokenProtocol(HttpProtocolPeers peers, KafkaProtocolEvents events,
                                @Value("${philo.id:1}") int philoId,
                                @Value("${philo.count:5}") int count) {
        log.warn("[philosopher-service] philoId={} PROTOCOLE À JETONS ACTIVÉ (philosopher.protocol.enabled=true)", philoId);
        return new TokenProtocol(philoId, count, peers, events,
                message -> log.info("[philosopher-service] philoId={} {}", philoId, message));
    }

    /** Retransmet la demande toutes les 2 s tant que le philosophe a faim (CONTRACT.md 5.6). */
    @Bean
    RequestRetransmitter requestRetransmitter(TokenProtocol protocol) {
        return new RequestRetransmitter(protocol);
    }

    public static class RequestRetransmitter {
        private final TokenProtocol protocol;

        RequestRetransmitter(TokenProtocol protocol) {
            this.protocol = protocol;
        }

        @Scheduled(fixedDelay = 2000)
        public void tick() {
            protocol.retransmitRequest();
        }
    }
}
