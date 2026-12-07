package com.projet.philosopher.token;

import com.projet.philosopher.common.PhilosopherMode;
import com.projet.philosopher.events.KafkaProtocolEvents;
import com.projet.philosopher.token.network.HttpProtocolPeers;

import com.projet.philosopher.common.PhilosopherMode;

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
 * Mode TOKEN (PHILOSOPHER_MODE=token, valeur par défaut) : tout le protocole à jetons n'est chargé que dans ce mode.
 * Les autres modes (voir PhilosopherMode) suivent le même principe avec leur propre valeur.
 * Variables lues (CONTRACT.md section 1) : PHILO_ID, PHILO_COUNT, PEERS_URL_TEMPLATE.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.TOKEN, matchIfMissing = true)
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
        log.warn("[philosopher-service] philoId={} PROTOCOLE À JETONS ACTIVÉ (PHILOSOPHER_MODE=token)", philoId);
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
