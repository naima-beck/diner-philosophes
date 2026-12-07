package com.projet.philosopher.supervisor;

import com.projet.philosopher.common.ForkAssignment;
import com.projet.philosopher.events.ProtocolEvents;

import com.projet.philosopher.events.ProtocolEvents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Les deux modes superviseur avec 5 philosophes et un faux superviseur en mémoire
 * (même règle que ForkController : une fourchette a au plus un détenteur).
 */
class SupervisorPhilosopherLoopTest {

    private static final int N = 5;

    /** Faux superviseur partagé par les 5 philosophes ; il journalise aussi les événements pour vérifier l'ordre. */
    static final class FakeSupervisor {
        final Map<Integer, Integer> holders = new HashMap<>();
        final List<String> log = Collections.synchronizedList(new ArrayList<>());
        int violations;

        SupervisorClient clientFor(int philoId) {
            return new SupervisorClient() {
                @Override
                public boolean acquire(int fork) {
                    synchronized (FakeSupervisor.this) {
                        Integer h = holders.get(fork);
                        if (h != null && h != philoId) return false;
                        holders.put(fork, philoId);
                        return true;
                    }
                }

                @Override
                public boolean acquireBoth(List<Integer> forks) {
                    synchronized (FakeSupervisor.this) {
                        for (int f : forks) {
                            Integer h = holders.get(f);
                            if (h != null && h != philoId) return false;
                        }
                        for (int f : forks) holders.put(f, philoId);
                        return true;
                    }
                }

                @Override
                public void release(int fork) {
                    synchronized (FakeSupervisor.this) {
                        if (Integer.valueOf(philoId).equals(holders.get(fork))) {
                            holders.remove(fork);
                            log.add("RELEASE " + philoId + " " + fork);
                        }
                    }
                }
            };
        }

        /** Événements publiés, avec le contrôle d'exclusion mutuelle du moniteur. */
        ProtocolEvents eventsFor(int philoId, Map<Integer, List<Integer>> declared) {
            return (event, clock, heldForks) -> {
                synchronized (FakeSupervisor.this) {
                    log.add(event + " " + philoId + " " + heldForks);
                    for (var other : declared.entrySet()) {
                        if (other.getKey() != philoId) {
                            for (int f : heldForks) if (other.getValue().contains(f)) violations++;
                        }
                    }
                    if (event.equals("EATING") && heldForks.size() != 2) violations++;
                    declared.put(philoId, heldForks);
                }
            };
        }

        synchronized Map<Integer, Integer> holdersCopy() {
            return new HashMap<>(holders);
        }
    }

    private final List<SupervisorPhilosopherLoop> loops = new ArrayList<>();

    private FakeSupervisor startTable(boolean atomic, long betweenForksMs) {
        FakeSupervisor sup = new FakeSupervisor();
        Map<Integer, List<Integer>> declared = new HashMap<>();
        for (int p = 1; p <= N; p++) {
            var loop = new SupervisorPhilosopherLoop(p, N, atomic, sup.eventsFor(p, declared), sup.clientFor(p),
                    5, 20, 5, 20, betweenForksMs);
            loop.start();
            loops.add(loop);
        }
        loops.forEach(SupervisorPhilosopherLoop::startCommand);
        return sup;
    }

    @AfterEach
    void tearDown() {
        loops.forEach(SupervisorPhilosopherLoop::shutdown);
    }

    private static long count(FakeSupervisor sup, String prefix) {
        synchronized (sup.log) {
            return sup.log.stream().filter(s -> s.startsWith(prefix)).count();
        }
    }

    @Test
    void modeVerrou_pasDInterblocageNiDeViolation() throws Exception {
        FakeSupervisor sup = startTable(true, 0);
        Thread.sleep(2000);

        for (int p = 1; p <= N; p++) {
            assertTrue(count(sup, "DONE " + p) > 5, "le philosophe " + p + " doit avoir mangé plusieurs fois");
        }
        assertEquals(0, sup.violations);
    }

    @Test
    void modeVerrou_fourchettesDuContratEtDoneAvantDeRendre() throws Exception {
        FakeSupervisor sup = startTable(true, 0);
        Thread.sleep(1000);
        loops.forEach(SupervisorPhilosopherLoop::stopCommand);
        Thread.sleep(200);

        List<String> log;
        synchronized (sup.log) {
            log = List.copyOf(sup.log);
        }
        // philosophe 1 : fourchettes (1-2) mod 5 = 4 et 0 (contrat §1)
        assertTrue(log.contains("EATING 1 [4, 0]"));
        // chaque RELEASE d'un philosophe suit son DONE
        for (int i = 0; i < log.size(); i++) {
            if (log.get(i).startsWith("RELEASE ")) {
                String philo = log.get(i).split(" ")[1];
                int lastDone = -1, lastEating = -1;
                for (int j = 0; j < i; j++) {
                    if (log.get(j).startsWith("DONE " + philo + " ")) lastDone = j;
                    if (log.get(j).startsWith("EATING " + philo + " ")) lastEating = j;
                }
                assertTrue(lastDone > lastEating, "RELEASE avant DONE : " + log.get(i));
            }
        }
    }

    @Test
    void modeNaif_interblocageQuandChacunTientSaFourchetteDeDroite() throws Exception {
        // 300 ms entre les deux fourchettes : les 5 philosophes ont tous pris leur 1re fourchette avant la 2de
        FakeSupervisor sup = startTable(false, 300);
        Thread.sleep(1500);

        assertEquals(0, count(sup, "EATING"), "personne ne doit pouvoir manger");
        Map<Integer, Integer> holders = sup.holdersCopy();
        assertEquals(N, holders.size(), "les 5 fourchettes sont prises");
        for (int p = 1; p <= N; p++) {
            assertEquals(p, holders.get(ForkAssignment.forksOf(p, N).get(0)), "chacun tient sa fourchette de droite");
        }
        assertEquals(0, sup.violations);
    }

    @Test
    void modeNaif_resetDebloqueEtRendLesFourchettes() throws Exception {
        FakeSupervisor sup = startTable(false, 300);
        Thread.sleep(1500);
        assertEquals(N, sup.holdersCopy().size());

        loops.forEach(l -> l.resetCommand(1));
        Thread.sleep(300);
        assertTrue(sup.holdersCopy().isEmpty(), "RESET rend toutes les fourchettes");

        // un RESET déjà vu (même gen) ne fait rien ; le START suivant relance la table
        loops.forEach(l -> l.resetCommand(1));
        loops.forEach(SupervisorPhilosopherLoop::startCommand);
        Thread.sleep(200);
        assertFalse(sup.holdersCopy().isEmpty());
    }
}
