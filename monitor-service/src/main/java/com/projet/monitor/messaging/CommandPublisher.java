package com.projet.monitor.messaging;

import com.projet.monitor.model.Command;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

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

    public void publish(Command command) {
        kafka.send(KafkaTopicsConfig.TOPIC_PHILOSOPHER_COMMANDS, KEY_ALL, command.toJson())
                .whenComplete((result, error) -> {
                    if (error != null) {
                        log.error("Commande {} NON envoyée à Kafka", command, error);
                    } else {
                        log.info("Commande {} publiée (partition={}, offset={})", command,
                                result.getRecordMetadata().partition(), result.getRecordMetadata().offset());
                    }
                });
    }
}
