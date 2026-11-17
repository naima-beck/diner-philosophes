package com.projet.philosopher.protocol;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static com.projet.philosopher.protocol.PhilosopherState.AVOIR_FAIM;
import static com.projet.philosopher.protocol.PhilosopherState.MANGER;
import static com.projet.philosopher.protocol.PhilosopherState.PENSER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Simulation aléatoire : ordre de livraison quelconque, doublons, pertes de demandes et de release.
 * Vérifie en continu l'exclusion mutuelle (checkExclusion) et l'unicité des jetons, puis que tout le monde finit par manger.
 * Ces tests montrent l'absence de violation sur beaucoup d'exécutions, ils ne remplacent pas une preuve formelle.
 */
class TokenProtocolSimulationTest {

    @Test
    void exclusionEtVivacitePourPlusieursGraines() {
        for (long seed = 1; seed <= 200; seed++) {
            runOnce(seed, 5, 3000, false);
        }
    }

    @Test
    void avecPertesDeDemandesEtDeReleaseEtDoublons() {
        for (long seed = 1; seed <= 200; seed++) {
            runOnce(seed, 5, 3000, true);
        }
    }

    @Test
    void autresTaillesDeTable() {
        for (int n : new int[]{2, 3, 4, 7}) {
            for (long seed = 1; seed <= 50; seed++) {
                runOnce(seed * 31 + n, n, 2000, true);
            }
        }
    }

    private void runOnce(long seed, int n, int steps, boolean faulty) {
        Random rnd = new Random(seed);
        SimNetwork net = new SimNetwork(n);

        for (int step = 0; step < steps; step++) {
            int action = rnd.nextInt(10);
            if (action < 5 && !net.pending.isEmpty()) {
                SimNetwork.Pending m = net.pending.remove(rnd.nextInt(net.pending.size()));   // ordre quelconque
                boolean droppable = !m.kind().equals("token");                                  // un jeton n'est jamais perdu (HTTP le retransmet)
                if (faulty && droppable && rnd.nextInt(5) == 0) {
                    continue;                                                                   // perte
                }
                if (faulty && rnd.nextInt(8) == 0) {
                    net.pending.add(m);                                                         // doublon : il sera livré une 2e fois
                }
                net.deliver(m);
            } else if (action < 7) {
                int p = 1 + rnd.nextInt(n);
                if (net.philo[p].state() == PENSER) {
                    net.philo[p].becomeHungry();
                }
            } else if (action < 9) {
                int p = 1 + rnd.nextInt(n);
                if (net.philo[p].state() == MANGER) {
                    net.philo[p].finishMeal();
                }
            } else {
                int p = 1 + rnd.nextInt(n);
                net.philo[p].retransmitRequest();
            }
            net.checkExclusion();
            for (int f = 0; f < n; f++) {
                assertEquals(1, net.tokenCount(f), "jeton de F" + f + " dupliqué ou perdu (graine " + seed + ")");
            }
        }

        // Fin : plus de nouvelle faim, plus de pertes. Les repas finissent, les demandes sont retransmises.
        int guard = 0;
        while (guard++ < 5000) {
            boolean busy = false;
            for (int p = 1; p <= n; p++) {
                if (net.philo[p].state() == MANGER) {
                    net.philo[p].finishMeal();
                    busy = true;
                } else if (net.philo[p].state() == AVOIR_FAIM) {
                    net.philo[p].retransmitRequest();
                    busy = true;
                }
            }
            int delivered = 0;
            while (!net.pending.isEmpty()) {
                net.deliverOldest();
                assertTrue(++delivered < 100000, "les messages ne s'arrêtent jamais : jeton qui tourne en boucle ? (graine " + seed + ")");
            }
            if (!busy) {
                break;
            }
        }
        List<Integer> stuck = new ArrayList<>();
        for (int p = 1; p <= n; p++) {
            if (net.philo[p].state() != PENSER) {
                stuck.add(p);
            }
        }
        assertTrue(stuck.isEmpty(), "philosophes bloqués " + stuck + " (graine " + seed + ", n=" + n + ")");
    }
}
