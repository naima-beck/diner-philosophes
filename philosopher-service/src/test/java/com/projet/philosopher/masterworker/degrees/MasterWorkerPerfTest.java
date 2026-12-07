package com.projet.philosopher.masterworker.degrees;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Mesures de performance du Master-Worker (sujet §5) : temps selon le nombre de Workers et la taille du graphe.
 * Désactivé par défaut (plusieurs dizaines de secondes). Lancer avec :
 *   mvn -pl philosopher-service test -Dtest=MasterWorkerPerfTest -Dperf=true
 * Tout tourne sur une seule machine, en vrai HTTP sur localhost : on mesure le coût de la distribution
 * (sérialisation JSON + réseau), pas un gain de calcul sur des machines séparées.
 */
@EnabledIfSystemProperty(named = "perf", matches = "true")
class MasterWorkerPerfTest {

    private static final int[] WORKERS = {1, 2, 4, 8};
    private static final int[] EDGES = {10_000, 100_000, 300_000};
    private static final int RUNS = 5;

    @Test
    void mesures() throws Exception {
        StringBuilder table = new StringBuilder("| Arêtes | Calcul local (ms) |");
        for (int w : WORKERS) table.append(" ").append(w).append(" Worker").append(w > 1 ? "s" : "").append(" (ms) |");
        table.append("\n|---|---|").append("---|".repeat(WORKERS.length)).append("\n");

        for (int edges : EDGES) {
            var graph = GraphGenerator.random(edges / 10, edges, 1);
            List<Long> local = new ArrayList<>();
            for (int r = 0; r < RUNS + 2; r++) {
                long t0 = System.nanoTime();
                GraphDegreePartitioner.computeLocalDegrees(graph.nodes(), graph.edges());
                if (r >= 2) local.add(System.nanoTime() - t0);   // 2 tours de chauffe
            }
            table.append("| ").append(edges).append(" | ").append(median(local)).append(" |");

            for (int w : WORKERS) {
                try (LocalCluster cluster = new LocalCluster(w)) {
                    List<Long> times = new ArrayList<>();
                    for (int r = 0; r < RUNS + 2; r++) {
                        long t0 = System.nanoTime();
                        cluster.compute(graph.nodes(), graph.edges());
                        if (r >= 2) times.add(System.nanoTime() - t0);
                    }
                    table.append(" ").append(median(times)).append(" |");
                }
            }
            table.append("\n");
        }
        System.out.println("\nMESURES MASTER-WORKER (médiane de " + RUNS + " exécutions, "
                + Runtime.getRuntime().availableProcessors() + " cœurs)\n" + table);
        java.nio.file.Files.writeString(java.nio.file.Path.of("target", "mesures-master-worker.md"), table.toString());
    }

    private static long median(List<Long> nanos) {
        List<Long> sorted = new ArrayList<>(nanos);
        Collections.sort(sorted);
        return Math.round(sorted.get(sorted.size() / 2) / 1e6);
    }
}
