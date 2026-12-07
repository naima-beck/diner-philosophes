package com.projet.philosopher.free;

import com.projet.philosopher.common.PhilosopherMode;
import com.projet.philosopher.events.ProtocolEvents;

import com.projet.philosopher.events.ProtocolEvents;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Component
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.FREE)
public class FreePhilosopherLoop implements Runnable {

    private final int philoId;
    private final ProtocolEvents events;
    private final long thinkMinMs;
    private final long thinkMaxMs;
    private final long eatMinMs;
    private final long eatMaxMs;

    private final Object gate = new Object();   // protège running, generation, lastGen, clock
    private boolean running;
    private int generation;
    private long lastGen;
    private long clock;
    private volatile boolean alive = true;
    private Thread worker;

    public FreePhilosopherLoop(
            @Value("${philo.id:1}") int philoId,
            ProtocolEvents events,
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
        synchronized (gate) {
            alive = false;
            generation++;
            gate.notifyAll();
        }
    }

    public void startCommand() {
        synchronized (gate) {
            running = true;
            gate.notifyAll();
        }
    }

    /** Suspend après le repas en cours. */
    public void stopCommand() {
        synchronized (gate) {
            running = false;
        }
    }

    /**
     * RESET : arrête tout, même un repas, et remet l'horloge à 0. Un gen déjà vu est ignoré.
     * Réveil par notifyAll et pas par Thread.interrupt() : un thread interrompu au mauvais moment
     * ne peut plus charger de classes depuis le jar Spring Boot et meurt.
     */
    public void resetCommand(long gen) {
        synchronized (gate) {
            if (gen > 0 && gen <= lastGen) return;
            if (gen > 0) lastGen = gen;
            running = false;
            generation++;
            clock = 0;
            gate.notifyAll();
        }
    }

    @Override
    public void run() {
        while (alive) {
            int gen;
            synchronized (gate) {
                while (!running && alive) {
                    try {
                        gate.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                if (!alive) return;
                gen = generation;
            }
            try {
                // 1. PENSER (durée aléatoire) ; un STOP pendant la réflexion empêche d'avoir faim
                if (!pause(gen, random(thinkMinMs, thinkMaxMs))) continue;
                synchronized (gate) {
                    if (!running) continue;
                }
                // 2. AVOIR FAIM (aucune fourchette à demander en mode FREE)
                if (!emit(gen, "HUNGRY")) continue;
                // 3. MANGER tout de suite : heldForks vide, aucune fourchette partagée en §1
                if (!emit(gen, "EATING")) continue;
                if (!pause(gen, random(eatMinMs, eatMaxMs))) continue;   // RESET pendant le repas : pas de DONE
                // 4. FIN DU REPAS, retour à PENSER (un STOP ne coupe jamais un repas avant DONE)
                emit(gen, "DONE");
            } catch (Throwable t) {
                // Ne jamais laisser mourir la boucle
                org.slf4j.LoggerFactory.getLogger(FreePhilosopherLoop.class)
                        .error("[philosopher-service] philoId={} erreur dans la boucle", philoId, t);
            }
        }
    }

    /** Publie l'événement si aucun RESET n'est passé entre-temps. */
    private boolean emit(int gen, String event) {
        long c;
        synchronized (gate) {
            if (generation != gen) return false;
            c = ++clock;
        }
        events.emit(event, c, List.of());
        return true;
    }

    /** Attend ms millisecondes ; renvoie false si un RESET a interrompu l'attente. */
    private boolean pause(int gen, long ms) {
        long deadline = System.currentTimeMillis() + ms;
        synchronized (gate) {
            while (generation == gen) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) return true;
                try {
                    gate.wait(left);
                } catch (InterruptedException e) {
                    return false;
                }
            }
            return false;
        }
    }

    private static long random(long min, long max) {
        return max <= min ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
    }
}
