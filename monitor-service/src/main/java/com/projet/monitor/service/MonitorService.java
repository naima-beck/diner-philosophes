package com.projet.monitor.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projet.monitor.model.ApplyResult;
import com.projet.monitor.model.HistoryEntry;
import com.projet.monitor.model.PhiloEventMessage;
import com.projet.monitor.model.Snapshot;
import com.projet.monitor.state.MonitorState;
import com.projet.monitor.state.Roster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Le chef d'orchestre du moniteur : reçoit le texte JSON d'un message Kafka,
 * le transforme en objet, le donne à MonitorState et journalise le résultat.
 *
 * Tranche 3 : c'est ici qu'on enverra aussi l'événement au navigateur (SSE).
 */
@Service
public class MonitorService {

    private static final Logger log = LoggerFactory.getLogger(MonitorService.class);
    private static final int MAX_HISTORY = 200;

    private final ObjectMapper mapper;
    private final MonitorState state = new MonitorState(Roster.defaultFive(), MAX_HISTORY);

    public MonitorService(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /** Point d'entrée : appelé par le listener Kafka avec le JSON brut. */
    public void onEventJson(String json) {
        PhiloEventMessage message;
        try {
            message = mapper.readValue(json, PhiloEventMessage.class);
        } catch (JsonProcessingException e) {
            log.warn("Message illisible, ignoré : {} ({})", json, e.getOriginalMessage());
            return;
        }

        ApplyResult result = state.apply(message);
        if (result.isRejected()) {
            log.warn("Événement rejeté ({}) : {}", result.rejection(), json);
            return;
        }

        for (String violation : result.violations()) {
            log.error("VIOLATION_EXCLUSION_MUTUELLE {}", violation);
        }
        log.info("philoId={} clock={} event={}", result.event().philoId(), result.event().clock(), result.event().event());
    }

    public Snapshot snapshot() {
        return state.snapshot();
    }

    public List<HistoryEntry> history() {
        return state.snapshot().history();
    }

    public void reset() {
        state.reset();
    }
}
