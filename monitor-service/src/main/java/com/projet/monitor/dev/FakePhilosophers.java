package com.projet.monitor.dev;

import com.projet.monitor.messaging.KafkaTopicsConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * OUTIL DE DEV, absent par défaut. Activé seulement avec monitor.fake-philosophers.enabled=true.
 * Remplace les vrais philosophes (Antonin/Axelle) : écoute START/STOP/RESET et publie de faux événements.
 * À supprimer ou laisser désactivé quand les vrais services existent.
 */
@Component
@ConditionalOnProperty(name = "monitor.fake-philosophers.enabled", havingValue = "true")
public class FakePhilosophers {

    private static final Logger log = LoggerFactory.getLogger(FakePhilosophers.class);

    private final KafkaTemplate<String, String> kafka;
    private final FakeTable table;
    private final AtomicBoolean running = new AtomicBoolean(false);

    public FakePhilosophers(KafkaTemplate<String, String> kafka,
                            @Value("${monitor.philo-count}") int philoCount) {
        this.kafka = kafka;
        this.table = new FakeTable(philoCount, new Random());
        log.warn("FAUX PHILOSOPHES ACTIVÉS (outil de dev) : envoie START depuis le dashboard");
    }

    // latest : on ignore les vieilles commandes restées dans le topic
    @KafkaListener(topics = KafkaTopicsConfig.TOPIC_PHILOSOPHER_COMMANDS,
            groupId = "fake-philosophers-group",
            properties = "auto.offset.reset=latest")
    public void onCommand(String payload) {
        synchronized (table) {
            if (payload.contains("\"START\"")) {
                running.set(true);
            } else if (payload.contains("\"STOP\"")) {
                running.set(false);
            } else if (payload.contains("\"RESET\"")) {
                running.set(false);
                table.reset();
            }
        }
        log.info("Faux philosophes : commande {} -> running={}", payload, running.get());
    }

    @Scheduled(fixedDelay = 700)
    public void tick() {
        if (!running.get()) {
            return;
        }
        java.util.List<String> messages;
        synchronized (table) {
            messages = table.step();
        }
        for (String message : messages) {
            String key = message.replaceAll(".*\"philoId\":(\\d+).*", "$1");
            kafka.send(KafkaTopicsConfig.TOPIC_PHILOSOPHER_EVENTS, key, message);
        }
    }
}
