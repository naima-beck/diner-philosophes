package com.projet.philosopher.free;

import com.projet.philosopher.common.PhilosopherMode;
import com.projet.philosopher.events.KafkaProtocolEvents;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.projet.philosopher.events.KafkaProtocolEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;

@Configuration
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.FREE)
public class FreeModeConfig {

    private static final Logger log = LoggerFactory.getLogger(FreeModeConfig.class);

    @Bean(destroyMethod = "close")
    public KafkaProtocolEvents freeKafkaProtocolEvents(
            @Value("${philo.id:1}") int philoId,
            KafkaTemplate<String, String> kafka,
            ObjectMapper mapper) {
        return new KafkaProtocolEvents(philoId, kafka, mapper);
    }

    @Bean
    public FreeCommandListener freeCommandListener(
            FreePhilosopherLoop loop,
            ObjectMapper mapper,
            @Value("${philo.id:1}") int philoId) {
        return new FreeCommandListener(loop, mapper, philoId);
    }

    public static class FreeCommandListener {
        private final FreePhilosopherLoop loop;
        private final ObjectMapper mapper;
        private final String myKey;

        public FreeCommandListener(FreePhilosopherLoop loop, ObjectMapper mapper, int philoId) {
            this.loop = loop;
            this.mapper = mapper;
            this.myKey = String.valueOf(philoId);
        }

        @KafkaListener(topics = "philosopher-commands",
                groupId = "philosopher-${philo.id:1}",
                properties = "auto.offset.reset=earliest")
        public void onCommand(@Payload String payload,
                              @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key) {
            if (key != null && !key.equals("all") && !key.equals(myKey)) return;
            try {
                var json = mapper.readTree(payload);
                String command = json.path("command").asText("");
                long gen = json.path("gen").asLong(-1);
                switch (command) {
                    case "START" -> loop.startCommand();
                    case "STOP" -> loop.stopCommand();
                    case "RESET" -> loop.resetCommand(gen);
                    default -> log.warn("[philosopher-service] philoId={} commande inconnue : {}", myKey, command);
                }
            } catch (Exception e) {
                log.warn("[philosopher-service] philoId={} commande illisible : {}", myKey, payload);
            }
        }
    }
}