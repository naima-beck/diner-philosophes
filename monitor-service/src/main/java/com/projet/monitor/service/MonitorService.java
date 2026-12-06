package com.projet.monitor.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projet.monitor.model.ApplyResult;
import com.projet.monitor.model.HistoryEntry;
import com.projet.monitor.model.PhiloEventMessage;
import com.projet.monitor.model.Snapshot;
import com.projet.monitor.sse.SseHub;
import com.projet.monitor.state.MonitorState;
import com.projet.monitor.state.Roster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * Chef d'orchestre : JSON Kafka -> MonitorState -> diffusion SSE aux navigateurs.
 * Un seul verrou autour de (apply + broadcast) et de (snapshot + connexion) : un client
 * qui se connecte ne peut ni rater ni recevoir en double un événement.
 */
@Service
public class MonitorService {

    private static final Logger log = LoggerFactory.getLogger(MonitorService.class);
    private static final int MAX_HISTORY = 200;

    private final ObjectMapper mapper;
    private final SseHub hub;
    private final MonitorState state;
    private final Object lock = new Object();

    public MonitorService(ObjectMapper mapper, SseHub hub,
                          @Value("${monitor.philo-count}") int philoCount,
                          @Value("${monitor.philosopher-mode}") String philosopherMode) {
        this.mapper = mapper;
        this.hub = hub;
        // En mode « free » (§1), les philosophes mangent sans fourchette : ce n'est pas une violation.
        boolean sharedForks = !"free".equalsIgnoreCase(philosopherMode.trim());
        this.state = new MonitorState(Roster.of(philoCount), MAX_HISTORY, sharedForks);
        log.info("Moniteur prêt pour {} philosophes, mode {}", philoCount, philosopherMode);
    }

    public SseEmitter connect() {
        synchronized (lock) {
            return hub.connect(state.snapshot());
        }
    }

    public void onEventJson(String json) {
        PhiloEventMessage message;
        try {
            message = mapper.readValue(json, PhiloEventMessage.class);
        } catch (JsonProcessingException e) {
            log.warn("Message illisible, ignoré : {} ({})", json, e.getOriginalMessage());
            return;
        }

        synchronized (lock) {
            ApplyResult result = state.apply(message);
            if (result.isRejected()) {
                log.warn("Événement rejeté ({}) : {}", result.rejection(), json);
                return;
            }
            for (String violation : result.violations()) {
                log.error("VIOLATION_EXCLUSION_MUTUELLE {}", violation);
            }
            log.info("philoId={} clock={} event={}", result.event().philoId(), result.event().clock(), result.event().event());
            hub.broadcast("philo-event", result.event());
        }
    }

    public Snapshot snapshot() {
        synchronized (lock) {
            return state.snapshot();
        }
    }

    public List<HistoryEntry> history() {
        return snapshot().history();
    }

    public void reset() {
        synchronized (lock) {
            state.reset();
            hub.broadcast("snapshot", state.snapshot());
        }
    }
}
