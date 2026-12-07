package com.projet.philosopher.supervisor;

import com.projet.philosopher.common.PhilosopherMode;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnExpression(PhilosopherMode.FORK_MANAGER_MODES)
public class SupervisorCommandListener {

    private static final Logger log = LoggerFactory.getLogger(SupervisorCommandListener.class);

    private final SupervisorPhilosopherLoop loop;
    private final ObjectMapper mapper;
    private final String myKey;

    public SupervisorCommandListener(SupervisorPhilosopherLoop loop, ObjectMapper mapper, @Value("${philo.id:1}") int philoId) {
        this.loop = loop;
        this.mapper = mapper;
        this.myKey = String.valueOf(philoId);
    }

    @KafkaListener(topics = "philosopher-commands",
            groupId = "philosopher-${philo.id:1}",
            properties = "auto.offset.reset=earliest")
    public void onCommand(@Payload String payload,
                          @Header(name = KafkaHeaders.RECEIVED_KEY, required = false) String key) {
        if (key != null && !key.equals("all") && !key.equals(myKey)) {
            return;
        }
        String command;
        long gen;
        try {
            var json = mapper.readTree(payload);
            command = json.path("command").asText("");
            gen = json.path("gen").asLong(-1);
        } catch (Exception e) {
            log.warn("[philosopher-service] philoId={} commande illisible : {}", myKey, payload);
            return;
        }
        log.info("[philosopher-service] philoId={} commande={} gen={}", myKey, command, gen);
        switch (command) {
            case "START" -> loop.startCommand();
            case "STOP" -> loop.stopCommand();
            case "RESET" -> loop.resetCommand(gen);
            default -> log.warn("[philosopher-service] philoId={} commande inconnue : {}", myKey, command);
        }
    }
}