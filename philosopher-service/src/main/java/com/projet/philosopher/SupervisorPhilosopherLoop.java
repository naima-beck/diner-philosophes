package com.projet.philosopher;

import com.projet.philosopher.protocol.KafkaProtocolEvents;
import com.projet.philosopher.protocol.ProtocolEvents;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.SUPERVISOR)
public class SupervisorPhilosopherLoop implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(SupervisorPhilosopherLoop.class);

    private final int philoId;
    private final ProtocolEvents events;
    private final RestClient supervisorClient;
    private final long thinkMinMs;
    private final long thinkMaxMs;
    private final long eatMinMs;
    private final long eatMaxMs;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean alive = new AtomicBoolean(true);
    private final AtomicLong clock = new AtomicLong(0);
    private final AtomicLong lastGen = new AtomicLong(0);
    private Thread worker;

    public SupervisorPhilosopherLoop(
            @Value("${philo.id:1}") int philoId,
            KafkaProtocolEvents events,
            @Value("${supervisor.url:http://supervisor-service:8090}") String supervisorUrl,
            @Value("${philosopher.think.min-ms:800}") long thinkMinMs,
            @Value("${philosopher.think.max-ms:2000}") long thinkMaxMs,
            @Value("${philosopher.eat.min-ms:800}") long eatMinMs,
            @Value("${philosopher.eat.max-ms:2000}") long eatMaxMs) {
        this.philoId = philoId;
        this.events = events;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(2000);
        this.supervisorClient = RestClient.builder()
                .baseUrl(supervisorUrl)
                .requestFactory(factory)
                .build();
        this.thinkMinMs = thinkMinMs;
        this.thinkMaxMs = thinkMaxMs;
        this.eatMinMs = eatMinMs;
        this.eatMaxMs = eatMaxMs;
    }

    @PostConstruct
    public void init() {
        worker = new Thread(this, "supervisor-philo-" + philoId);
        worker.setDaemon(true);
        worker.start(); log.info("[philosopher-service] philoId={} url={}", philoId, supervisorClient);
    }

    @PreDestroy
    public void shutdown() {
        alive.set(false);
        // no interrupt on reset
    }

    public void startCommand() {
        running.set(true);
    }

    public void stopCommand() {
        running.set(false);
    }

    public void resetCommand(long gen) {
        if (gen > 0 && gen <= lastGen.get()) return;
        if (gen > 0) lastGen.set(gen);
        running.set(false);
        clock.set(0);
        releaseFork(philoId - 1);
        releaseFork(philoId % 5);
        // no interrupt on reset
    }

    @Override
    public void run() {
        int leftFork = philoId - 1;
        int rightFork = philoId % 5;

        while (alive.get()) {
            try {
                if (!running.get()) {
                    Thread.sleep(100);
                    continue;
                }
                // 1. PENSER
                sleepRandom(200, 500);
                if (!running.get()) continue;

                // 2. AVOIR FAIM
                log.info("[philosopher-service] philoId={} passe a HUNGRY", philoId); long cHungry = clock.incrementAndGet();
                events.emit("HUNGRY", cHungry, List.of());

                // 3. DEMANDER LES 2 FOURCHETTES EN UNE SEULE OPERATION ATOMIQUE
                while (running.get() && !acquireBothForks(leftFork, rightFork)) {
                    Thread.sleep(50);
                }
                if (!running.get()) {
                    releaseFork(leftFork);
                    releaseFork(rightFork);
                    continue;
                }

                // 4. MANGER avec les 2 fourchettes
                log.info("[philosopher-service] philoId={} passe a EATING", philoId); long cEating = clock.incrementAndGet();
                events.emit("EATING", cEating, List.of(leftFork, rightFork));
                sleepRandom(200, 500);

                // 5. LIBERER LES 2 FOURCHETTES ET TERMINER
                releaseFork(leftFork);
                releaseFork(rightFork);
                long cDone = clock.incrementAndGet();
                events.emit("DONE", cDone, List.of());
            } catch (InterruptedException e) {
                if (!alive.get()) { Thread.currentThread().interrupt(); break; }
                if (!alive.get()) break;
            } catch (Throwable t) {
                log.error("[philosopher-service] philoId={} erreur : ", philoId, t);
            }
        }
    }

    private boolean acquireBothForks(int leftFork, int rightFork) {
        try {
            Map<?, ?> res = supervisorClient.post()
                    .uri("/forks/acquire-both")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("philoId", philoId, "leftFork", leftFork, "rightFork", rightFork))
                    .retrieve()
                    .body(Map.class);
            return res != null && Boolean.TRUE.equals(res.get("granted"));
        } catch (Exception e) { return false;
        }
    }

    private void releaseFork(int forkId) {
        try {
            supervisorClient.post()
                    .uri("/forks/" + forkId + "/release")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("philoId", philoId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (Exception ignored) {}
    }

    private void sleepRandom(long min, long max) throws InterruptedException {
        long delay = (max <= min) ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
        Thread.sleep(delay);
    }
}