package com.projet.philosopher.token;

import com.projet.philosopher.common.PhilosopherMode;

import com.projet.philosopher.common.PhilosopherMode;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * Reçoit START / STOP / RESET sur "philosopher-commands" (CONTRACT.md 2.2).
 * Chaque philosophe a son propre groupe Kafka : tous reçoivent toutes les commandes.
 * "earliest" ne joue qu'au tout premier démarrage d'un philosophe (groupe Kafka sans offset enregistré) ;
 * ensuite il reprend là où il s'était arrêté. Avec "latest", une commande publiée pendant que le philosophe
 * se connectait à Kafka était perdue : sur un déploiement neuf, le premier START restait sans effet.
 * Rejouer l'historique est sans danger : la dernière commande l'emporte, et un RESET déjà vu est ignoré (gen).
 */
@Component
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.TOKEN, matchIfMissing = true)
public class PhilosopherCommandListener {

    private static final Logger log = LoggerFactory.getLogger(PhilosopherCommandListener.class);

    private final TokenPhilosopherLoop loop;
    private final ObjectMapper mapper;
    private final String myKey;

    public PhilosopherCommandListener(TokenPhilosopherLoop loop, ObjectMapper mapper, @Value("${philo.id:1}") int philoId) {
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
            return;   // commande adressée à un autre philosophe
        }
        String command;
        long gen;
        try {
            var json = mapper.readTree(payload);
            command = json.path("command").asText("");
            gen = json.path("gen").asLong(-1);   // -1 : RESET sans gen (ancien format)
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
