package com.projet.philosopher.events;

import com.projet.philosopher.token.TokenProtocol;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Publie HUNGRY / EATING / DONE sur "philosopher-events", clé = philoId (CONTRACT.md 2.1).
 * Un seul thread d'envoi : l'ordre des événements est conservé et TokenProtocol n'est jamais bloqué si Kafka est lent.
 */
public class KafkaProtocolEvents implements ProtocolEvents, AutoCloseable {

    public static final String TOPIC = "philosopher-events";
    private static final Logger log = LoggerFactory.getLogger(KafkaProtocolEvents.class);
    private static final DateTimeFormatter ISO_MILLIS =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    private final int philoId;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final ExecutorService sender = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "protocol-kafka");
        t.setDaemon(true);
        return t;
    });

    public KafkaProtocolEvents(int philoId, KafkaTemplate<String, String> kafka, ObjectMapper mapper) {
        this.philoId = philoId;
        this.kafka = kafka;
        this.mapper = mapper;
    }

    @Override
    public void emit(String event, long clock, List<Integer> heldForks) {
        Map<String, Object> message = new LinkedHashMap<>();
        message.put("philoId", philoId);
        message.put("event", event);
        message.put("clock", clock);
        message.put("timestamp", ISO_MILLIS.format(Instant.now()));
        message.put("heldForks", heldForks);
        log.info("[philosopher-service] philoId={} clock={} event={}", philoId, clock, event);
        sender.execute(() -> {
            try {
                kafka.send(TOPIC, String.valueOf(philoId), mapper.writeValueAsString(message));
            } catch (JsonProcessingException | RuntimeException e) {
                log.error("[philosopher-service] philoId={} clock={} event={} NON envoyé à Kafka", philoId, clock, event, e);
            }
        });
    }

    /** La tâche passe derrière les envois déjà en file (un seul thread), puis flush() attend leurs accusés de réception. */
    @Override
    public void awaitDelivered() {
        try {
            sender.submit(kafka::flush).get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.warn("[philosopher-service] philoId={} accusé de réception Kafka non reçu à temps : {}", philoId, e.toString());
        }
    }

    @Override
    public void close() {
        sender.shutdown();
    }
}
