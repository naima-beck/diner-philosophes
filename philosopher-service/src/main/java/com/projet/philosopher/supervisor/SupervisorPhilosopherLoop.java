package com.projet.philosopher.supervisor;

import com.projet.philosopher.common.ForkAssignment;
import com.projet.philosopher.common.PhilosopherMode;
import com.projet.philosopher.events.ProtocolEvents;
import com.projet.philosopher.zookeeper.ZooKeeperForkClient;

import com.projet.philosopher.events.ProtocolEvents;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Boucle penser / avoir faim / manger des philosophes qui passent par le superviseur.
 *
 * Deux modes (CONTRACT.md §1) :
 *  - supervisor (§2, naïf) : demande sa fourchette de droite, la garde, puis demande celle de gauche.
 *    Si les N philosophes tiennent chacun leur fourchette de droite, plus personne ne peut avoir
 *    celle de gauche : c'est l'interblocage que le sujet demande d'observer.
 *  - supervisor-lock (§3.1, §3.2) : demande les deux fourchettes en une seule opération
 *    (/forks/acquire-both, tout ou rien). Un philosophe ne tient jamais une seule fourchette :
 *    l'attente circulaire est impossible, donc pas d'interblocage.
 *  - zookeeper (§3.4) : même boucle que supervisor-lock, mais les fourchettes sont des verrous
 *    ZooKeeper (ZooKeeperForkClient), pris dans un ordre fixe (la plus petite d'abord).
 *
 * Fourchettes : ForkAssignment.forksOf(philoId, N), la même convention que partout (contrat §1).
 *
 * En mode naïf, quand la première fourchette est obtenue, le philosophe publie un second HUNGRY
 * avec cette fourchette dans heldForks : le dashboard montre alors qui tient quoi pendant l'interblocage.
 *
 * Commandes (contrat §2.2) : STOP suspend après le repas en cours (un philosophe qui a déjà faim
 * va jusqu'au bout de son repas : il ne quitte pas l'état AVOIR_FAIM sans DONE). RESET interrompt
 * tout, même un repas ou un interblocage, rend les fourchettes et remet l'horloge à 0 ; le moniteur
 * remet son propre état à zéro au même moment.
 */
@Component
@ConditionalOnExpression(PhilosopherMode.FORK_MANAGER_MODES)
public class SupervisorPhilosopherLoop {

    private static final Logger log = LoggerFactory.getLogger(SupervisorPhilosopherLoop.class);
    private static final long RETRY_MS = 100;

    private final int philoId;
    private final boolean atomic;
    private final ProtocolEvents events;
    private final SupervisorClient supervisor;
    private final List<Integer> forks;          // [droite, gauche]
    private final long thinkMinMs;
    private final long thinkMaxMs;
    private final long eatMinMs;
    private final long eatMaxMs;
    private final long betweenForksMs;

    private final Object gate = new Object();   // protège running, generation, lastGen, clock
    private boolean running;
    private int generation;
    private long lastGen;
    private long clock;
    private volatile boolean alive = true;
    private Thread thread;

    /** Fourchettes accordées par le superviseur et pas encore rendues. N'est lu et écrit que par le thread de la boucle. */
    private final List<Integer> held = new ArrayList<>();

    /** Signale qu'un cycle doit s'arrêter : STOP avant d'avoir faim, ou RESET. */
    private static final class Abort extends Exception {
        Abort() {
            super(null, null, false, false);
        }
    }

    @Autowired
    public SupervisorPhilosopherLoop(
            @Value("${philo.id:1}") int philoId,
            @Value("${philo.count:5}") int philoCount,
            PhilosopherMode mode,
            ProtocolEvents events,
            SupervisorClient supervisor,
            @Value("${philosopher.think.min-ms:800}") long thinkMinMs,
            @Value("${philosopher.think.max-ms:2000}") long thinkMaxMs,
            @Value("${philosopher.eat.min-ms:800}") long eatMinMs,
            @Value("${philosopher.eat.max-ms:2000}") long eatMaxMs,
            @Value("${philosopher.supervisor.between-forks-ms:1000}") long betweenForksMs) {
        this(philoId, philoCount, !PhilosopherMode.SUPERVISOR.equals(mode.value()), events, supervisor,
                thinkMinMs, thinkMaxMs, eatMinMs, eatMaxMs, betweenForksMs);
    }

    /**
     * @param atomic         true = supervisor-lock ou zookeeper (acquireBoth) ; false = supervisor (une fourchette puis l'autre)
     * @param betweenForksMs mode naïf seulement : pause entre la 1re et la 2de fourchette. Elle élargit la
     *                       fenêtre où chacun tient une seule fourchette, pour que l'interblocage arrive vite
     *                       pendant une démonstration. Avec 0, il arrive quand même, mais plus rarement.
     */
    public SupervisorPhilosopherLoop(int philoId, int philoCount, boolean atomic, ProtocolEvents events,
                              SupervisorClient supervisor, long thinkMinMs, long thinkMaxMs,
                              long eatMinMs, long eatMaxMs, long betweenForksMs) {
        this.philoId = philoId;
        this.atomic = atomic;
        this.events = events;
        this.supervisor = supervisor;
        this.forks = ForkAssignment.forksOf(philoId, philoCount);
        this.thinkMinMs = thinkMinMs;
        this.thinkMaxMs = Math.max(thinkMinMs, thinkMaxMs);
        this.eatMinMs = eatMinMs;
        this.eatMaxMs = Math.max(eatMinMs, eatMaxMs);
        this.betweenForksMs = Math.max(0, betweenForksMs);
    }

    @PostConstruct
    public void start() {
        thread = new Thread(this::loop, "supervisor-philo-" + philoId);
        thread.setDaemon(true);
        thread.start();
        log.info("[philosopher-service] philoId={} gestionnaire={} acquisition={} fourchettes={}",
                philoId, supervisor.getClass().getSimpleName(), atomic ? "les deux" : "une puis l'autre", forks);
    }

    @PreDestroy
    public void shutdown() {
        synchronized (gate) {
            alive = false;
            generation++;
            gate.notifyAll();
        }
    }

    // ---------------------------------------------------------------- commandes (CONTRACT.md 2.2)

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
     * RESET : tout s'arrête, même un repas ; la boucle rend ses fourchettes. Un gen déjà vu est ignoré.
     * On réveille la boucle avec notifyAll, jamais avec Thread.interrupt() : un thread interrompu pendant
     * un appel HTTP ne peut plus charger de classes depuis le jar Spring Boot (NoClassDefFoundError)
     * et meurt. C'est arrivé en test sous Docker.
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

    // ---------------------------------------------------------------- boucle

    private void loop() {
        while (alive) {
            int gen;
            try {
                gen = awaitRunning();
            } catch (Abort e) {
                return;   // arrêt du service
            }
            try {
                cycle(gen);
            } catch (Abort e) {
                // RESET (ou STOP avant d'avoir faim) : on rend ses deux fourchettes, sans publier DONE.
                // Les deux, pas seulement celles de held : un acquire accordé dont la réponse est arrivée
                // après le timeout HTTP est inconnu du philosophe. Rendre une fourchette qu'on n'a pas = 403, sans effet.
                releaseMine();
            } catch (Throwable t) {
                // Jamais laisser mourir la boucle : un philosophe sans boucle garderait ses fourchettes pour toujours
                log.error("[philosopher-service] philoId={} erreur dans la boucle", philoId, t);
                releaseMine();
                quietPause(1000);
            }
        }
    }

    private int awaitRunning() throws Abort {
        synchronized (gate) {
            while (!running && alive) {
                try {
                    gate.wait();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new Abort();
                }
            }
            if (!alive) throw new Abort();
            return generation;
        }
    }

    /** Attend ms millisecondes ; un RESET (changement de génération) réveille et interrompt l'attente. */
    private void pause(int gen, long ms) throws Abort {
        long deadline = System.currentTimeMillis() + ms;
        synchronized (gate) {
            while (generation == gen) {
                long left = deadline - System.currentTimeMillis();
                if (left <= 0) return;
                try {
                    gate.wait(left);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new Abort();
                }
            }
            throw new Abort();
        }
    }

    private static void quietPause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void cycle(int gen) throws Abort {
        // 1. PENSER (un STOP pendant la réflexion empêche d'avoir faim)
        pause(gen, random(thinkMinMs, thinkMaxMs));
        checkStillRunning(gen);

        // 2. AVOIR FAIM
        emit(gen, "HUNGRY", List.of());

        // 3. PRENDRE LES FOURCHETTES
        if (atomic) {
            while (!supervisor.acquireBoth(forks)) {
                pause(gen, RETRY_MS);
            }
            held.addAll(forks);
            checkNoReset(gen);   // RESET arrivé pendant l'appel HTTP : finally rend les fourchettes
        } else {
            acquireOne(gen, forks.get(0));
            emit(gen, "HUNGRY", List.copyOf(held));   // le dashboard voit la fourchette tenue
            pause(gen, betweenForksMs);
            acquireOne(gen, forks.get(1));
        }

        // 4. MANGER (un STOP n'interrompt pas un repas ; un RESET, si)
        emit(gen, "EATING", List.copyOf(held));
        pause(gen, random(eatMinMs, eatMaxMs));

        // 5. DONE d'abord, confirmé par Kafka, puis rendre les fourchettes : le voisin ne peut pas annoncer
        //    EATING avec une fourchette que ce philosophe n'a pas encore déclarée rendue. Sans cette attente,
        //    on a observé sous Docker un DONE arrivé au moniteur 700 ms après le rendu de la fourchette.
        emit(gen, "DONE", List.of());
        events.awaitDelivered();   // le DONE est dans Kafka avant que la fourchette soit rendue
        releaseAll();
    }

    /** Mode naïf : redemande la fourchette jusqu'à l'obtenir, en gardant celles déjà obtenues. */
    private void acquireOne(int gen, int fork) throws Abort {
        while (!supervisor.acquire(fork)) {
            pause(gen, RETRY_MS);
        }
        held.add(fork);
        checkNoReset(gen);
    }

    /** Rend les deux fourchettes de ce philosophe, détenues ou non (après un RESET ou une erreur). */
    private void releaseMine() {
        held.clear();
        for (int fork : forks) {
            supervisor.release(fork);
        }
    }

    private void releaseAll() {
        for (int fork : held) {
            supervisor.release(fork);
        }
        held.clear();
    }

    private void checkStillRunning(int gen) throws Abort {
        synchronized (gate) {
            if (!running || generation != gen) throw new Abort();
        }
    }

    private void checkNoReset(int gen) throws Abort {
        synchronized (gate) {
            if (generation != gen) throw new Abort();
        }
    }

    /** Publie l'événement seulement si aucun RESET n'est passé entre-temps (sinon horloge et état seraient faux). */
    private void emit(int gen, String event, List<Integer> heldForks) throws Abort {
        long c;
        synchronized (gate) {
            if (generation != gen) throw new Abort();
            c = ++clock;
        }
        events.emit(event, c, heldForks);
    }

    private static long random(long min, long max) {
        return max <= min ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
    }
}
