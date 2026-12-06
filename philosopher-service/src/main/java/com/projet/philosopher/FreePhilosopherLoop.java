package com.projet.philosopher;

import com.projet.philosopher.protocol.KafkaProtocolEvents;
import com.projet.philosopher.protocol.ProtocolEvents;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

@Component
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.FREE)
public class FreePhilosopherLoop implements Runnable {

    private final int philoId;
    private final ProtocolEvents events;
    private final long thinkMinMs;
    private final long thinkMaxMs;
    private final long eatMinMs;
    private final long eatMaxMs;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean alive = new AtomicBoolean(true);
    private final AtomicLong clock = new AtomicLong(0);
    private final AtomicLong lastGen = new AtomicLong(0);
    private Thread worker;

    public FreePhilosopherLoop(
            @Value("${philo.id:1}") int philoId,
            KafkaProtocolEvents events,
            @Value("${philosopher.think.min-ms:800}") long thinkMinMs,
            @Value("${philosopher.think.max-ms:2000}") long thinkMaxMs,
            @Value("${philosopher.eat.min-ms:800}") long eatMinMs,
            @Value("${philosopher.eat.max-ms:2000}") long eatMaxMs) {
        this.philoId = philoId;
        this.events = events;
        this.thinkMinMs = thinkMinMs;
        this.thinkMaxMs = thinkMaxMs;
        this.eatMinMs = eatMinMs;
        this.eatMaxMs = eatMaxMs;
    }

    @PostConstruct
    public void init() {
        worker = new Thread(this, "free-philo-" + philoId);
        worker.setDaemon(true);
        worker.start();
    }

    @PreDestroy
    public void shutdown() {
        alive.set(false);
        if (worker != null) worker.interrupt();
    }

    public void startCommand() {
        running.set(true);
    }

    public void stopCommand() {
        running.set(false);
    }

    public void resetCommand(long gen) {
        if (gen > 0 && gen <= lastGen.get()) return; // RESET déjà traité
        if (gen > 0) lastGen.set(gen);
        running.set(false);
        clock.set(0);
        if (worker != null) worker.interrupt();
    }

    @Override
    public void run() {
        while (alive.get()) {
            try {
                if (!running.get()) {
                    Thread.sleep(100);
                    continue;
                }
                // 1. PENSER (durée aléatoire)
                sleepRandom(thinkMinMs, thinkMaxMs);
                if (!running.get()) continue;

                // 2. AVOIR FAIM (aucune fourchette demandée en mode FREE)
                long cHungry = clock.incrementAndGet();
                events.emit("HUNGRY", cHungry, List.of());

                // 3. MANGER immédiatement (heldForks vide car aucune fourchette partagée en §1)
                long cEating = clock.incrementAndGet();
                events.emit("EATING", cEating, List.of());
                sleepRandom(eatMinMs, eatMaxMs);

                // 4. FIN DU REPAS -> retour à PENSER (ne coupe jamais un repas avant DONE)
                long cDone = clock.incrementAndGet();
                events.emit("DONE", cDone, List.of());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                if (!alive.get()) break;
            }
        }
    }

    private void sleepRandom(long min, long max) throws InterruptedException {
        long delay = (max <= min) ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
        Thread.sleep(delay);
    }
}