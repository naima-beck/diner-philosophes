package com.projet.monitor.messaging;

import com.projet.monitor.model.Command;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicLong;

/** Dépose une commande dans le topic "philosopher-commands". */
@Component
public class CommandPublisher {

    private static final Logger log = LoggerFactory.getLogger(CommandPublisher.class);

    private final KafkaTemplate<String, String> kafka;

    public CommandPublisher(KafkaTemplate<String, String> kafka) {
        this.kafka = kafka;
    }

    /** Clé Kafka des commandes destinées à tous les philosophes (CONTRACT.md, section 2). */
    public static final String KEY_ALL = "all";

    private final AtomicLong lastGen = new AtomicLong();

    /**
     * Génération d'un RESET (CONTRACT.md 5.10) : l'heure en millisecondes, forcée strictement croissante.
     * Elle reste croissante même si le moniteur redémarre, contrairement à un simple compteur.
     */
    long nextGeneration() {
        return lastGen.updateAndGet(last -> Math.max(System.currentTimeMillis(), last + 1));
    }

    public void publish(Command command) {
        String json = command == Command.RESET ? command.toJson(nextGeneration()) : command.toJson();
        kafka.send(KafkaTopicsConfig.TOPIC_PHILOSOPHER_COMMANDS, KEY_ALL, json)
                .whenComplete((result, error) -> {
                    if (error != null) {
                        log.error("Commande {} NON envoyée à Kafka", json, error);
                    } else {
                        log.info("Commande {} publiée (partition={}, offset={})", json,
                                result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                    }
                });
    }
}
