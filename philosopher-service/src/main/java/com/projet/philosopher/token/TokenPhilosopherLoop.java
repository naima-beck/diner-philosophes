package com.projet.philosopher.token;

import com.projet.philosopher.common.PhilosopherMode;
import com.projet.philosopher.token.network.HttpProtocolPeers;

import com.projet.philosopher.common.PhilosopherMode;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Boucle penser, avoir faim, manger pour la version à jetons. Elle ne fait que piloter TokenProtocol :
 * becomeHungry() puis awaitEating() puis finishMeal(). Si la boucle de la section 1 (philosophe de base)
 * existe déjà, on peut la réutiliser à la place en appelant ces trois méthodes.
 * START / STOP / RESET viennent de PhilosopherCommandListener.
 */
@Component
@ConditionalOnProperty(name = PhilosopherMode.PROPERTY, havingValue = PhilosopherMode.TOKEN, matchIfMissing = true)
public class TokenPhilosopherLoop {

    private static final Logger log = LoggerFactory.getLogger(TokenPhilosopherLoop.class);

    private final TokenProtocol protocol;
    private final HttpProtocolPeers peers;
    private final int thinkMinMs;
    private final int thinkMaxMs;
    private final int eatMinMs;
    private final int eatMaxMs;

    private final Object gate = new Object();   // protège (generation, running) et l'enchaînement "test + appel"
    private boolean running;
    private int generation;
    private Thread thread;

    public TokenPhilosopherLoop(TokenProtocol protocol, HttpProtocolPeers peers,
                                @Value("${philosopher.think.min-ms:1000}") int thinkMinMs,
                                @Value("${philosopher.think.max-ms:4000}") int thinkMaxMs,
                                @Value("${philosopher.eat.min-ms:1000}") int eatMinMs,
                                @Value("${philosopher.eat.max-ms:3000}") int eatMaxMs) {
        this.protocol = protocol;
        this.peers = peers;
        this.thinkMinMs = thinkMinMs;
        this.thinkMaxMs = Math.max(thinkMinMs, thinkMaxMs);
        this.eatMinMs = eatMinMs;
        this.eatMaxMs = Math.max(eatMinMs, eatMaxMs);
    }

    @PostConstruct
    void start() {
        thread = new Thread(this::loop, "token-philosopher-loop");
        thread.setDaemon(true);
        thread.start();
    }

    @PreDestroy
    void stopThread() {
        thread.interrupt();
    }

    // ---------------------------------------------------------------- commandes (CONTRACT.md 2.2)

    public void startCommand() {
        synchronized (gate) {
            running = true;
            gate.notifyAll();
        }
    }

    /** Suspend après le repas en cours : un repas commencé n'est jamais coupé. */
    public void stopCommand() {
        synchronized (gate) {
            running = false;
        }
    }

    /** RESET sans génération (ancien format de commande) : réinitialise sans changer de génération. */
    public void resetCommand() {
        resetCommand(-1);
    }

    /**
     * RESET de génération newGen (fixée par le moniteur, CONTRACT.md 5.10).
     * Un RESET déjà traité (même gen, Kafka peut livrer deux fois) ou plus ancien est ignoré.
     */
    public void resetCommand(long newGen) {
        synchronized (gate) {
            if (newGen >= 0 && newGen <= protocol.generation()) {
                return;
            }
            running = false;
            generation++;
            peers.cancelPending();
            protocol.reset(newGen >= 0 ? newGen : protocol.generation());
        }
    }

    // ---------------------------------------------------------------- boucle

    private void loop() {
        try {
            while (!Thread.currentThread().isInterrupted()) {
                int gen = waitUntilRunning();
                if (!sleepRandom(thinkMinMs, thinkMaxMs, gen)) {
                    continue;
                }
                synchronized (gate) {
                    if (gen != generation || !running) {
                        continue;   // RESET ou STOP pendant la réflexion
                    }
                    protocol.becomeHungry();
                }
                while (gen == currentGeneration() && !protocol.awaitEating(500)) {
                    // on attend les jetons
                }
                if (gen != currentGeneration()) {
                    continue;
                }
                if (!sleepRandom(eatMinMs, eatMaxMs, gen)) {
                    continue;
                }
                synchronized (gate) {
                    if (gen == generation) {
                        protocol.finishMeal();
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            log.error("[philosopher-service] boucle arrêtée sur erreur", e);
        }
    }

    private int waitUntilRunning() throws InterruptedException {
        synchronized (gate) {
            while (!running) {
                gate.wait();
            }
            return generation;
        }
    }

    private int currentGeneration() {
        synchronized (gate) {
            return generation;
        }
    }

    /** Dort par tranches de 100 ms ; faux si un RESET est arrivé entre-temps. */
    private boolean sleepRandom(int minMs, int maxMs, int gen) throws InterruptedException {
        long remaining = minMs + (maxMs > minMs ? ThreadLocalRandom.current().nextLong(maxMs - minMs + 1) : 0);
        while (remaining > 0) {
            long step = Math.min(100, remaining);
            Thread.sleep(step);
            remaining -= step;
            if (gen != currentGeneration()) {
                return false;
            }
        }
        return true;
    }
}
