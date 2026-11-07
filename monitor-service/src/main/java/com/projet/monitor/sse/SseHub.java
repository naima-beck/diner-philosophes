package com.projet.monitor.sse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Gère les navigateurs connectés en SSE et leur diffuse les messages. */
@Component
public class SseHub {

    private static final Logger log = LoggerFactory.getLogger(SseHub.class);

    // Liste "thread-safe" : des clients se connectent/déconnectent pendant qu'on diffuse.
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();

    /** Ouvre un flux, envoie tout de suite le snapshot, puis enregistre le client. */
    public SseEmitter connect(Object snapshot) {
        SseEmitter emitter = new SseEmitter(0L); // 0 = pas de timeout
        Runnable remove = () -> emitters.remove(emitter);
        emitter.onCompletion(remove);
        emitter.onTimeout(remove);
        emitter.onError(e -> remove.run());
        try {
            emitter.send(SseEmitter.event().name("snapshot").data(snapshot, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            emitter.completeWithError(e);
            return emitter;
        }
        emitters.add(emitter);
        log.info("Client SSE connecté ({} au total)", emitters.size());
        return emitter;
    }

    public void broadcast(String name, Object data) {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException e) {
                emitters.remove(emitter);
            }
        }
    }

    /** Commentaire invisible toutes les 15 s pour que proxys/navigateurs ne coupent pas la connexion. */
    @Scheduled(fixedRate = 15000)
    public void heartbeat() {
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().comment("ping"));
            } catch (IOException | IllegalStateException e) {
                emitters.remove(emitter);
            }
        }
    }
}
