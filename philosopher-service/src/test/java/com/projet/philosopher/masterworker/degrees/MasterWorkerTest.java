package com.projet.philosopher.masterworker.degrees;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MasterWorkerTest {

    @Test
    void partitionAndAggregateWithoutDoubleCounting() {
        List<String> nodes = List.of("A", "B", "C", "D", "E");
        List<List<String>> edges = List.of(
                List.of("A", "B"),
                List.of("A", "C"),
                List.of("B", "C"),
                List.of("C", "D")
        );

        var slices = GraphDegreePartitioner.partition(nodes, edges, 4);
        assertEquals(4, slices.size());

        // Chaque arête ne doit apparaître que dans une seule partition (celle de son nœud source)
        int totalPartitionedEdges = slices.stream().mapToInt(s -> s.edges().size()).sum();
        assertEquals(edges.size(), totalPartitionedEdges);

        Map<String, Integer> aggregated = new LinkedHashMap<>();
        for (var slice : slices) {
            Map<String, Integer> partial =
                    GraphDegreePartitioner.computeLocalDegrees(slice.nodes(), slice.edges());
            partial.forEach((k, v) -> aggregated.merge(k, v, Integer::sum));
        }

        assertEquals(2, aggregated.get("A")); // (A,B), (A,C)
        assertEquals(2, aggregated.get("B")); // (A,B), (B,C)
        assertEquals(3, aggregated.get("C")); // (A,C), (B,C), (C,D)
        assertEquals(1, aggregated.get("D")); // (C,D)
        assertEquals(0, aggregated.get("E")); // sommet isolé
    }

    @Test
    void uneBoucleCompteDeuxDansLeDegre() {
        assertEquals(2, GraphDegreePartitioner.computeLocalDegrees(List.of("A"), List.of(List.of("A", "A"))).get("A"));
    }

    @Test
    void routesDuContrat() {
        MasterWorkerService service = new MasterWorkerService(1, 1, "http://localhost:{port}", new ObjectMapper());
        MasterWorkerController controller = new MasterWorkerController(service, 1);
        try {
            assertEquals(HttpStatus.OK, controller.health().getStatusCode());
            assertEquals(HttpStatus.BAD_REQUEST, controller.receiveTask(new TaskPayload(null, 0, List.of(), List.of(), null)).getStatusCode());
            assertFalse(service.receiveWorkerResult(new ResultPayload("t-inconnue", Map.of("u", 1))));
        } finally {
            service.shutdown();
        }
    }

    /** Un même résultat reçu deux fois (relance après timeout) n'est compté qu'une fois. */
    @Test
    void unResultatRecuDeuxFoisNEstCompteQuUneFois() throws Exception {
        MasterWorkerService service = new MasterWorkerService(1, 1, "http://localhost:{port}", new ObjectMapper());
        try {
            var job = service.openJob("j1", Set.of("t-1", "t-2"));

            assertTrue(service.receiveWorkerResult(new ResultPayload("t-1", Map.of("A", 2, "B", 1))));
            assertFalse(service.receiveWorkerResult(new ResultPayload("t-1", Map.of("A", 2, "B", 1))));
            assertFalse(job.completion.isDone());

            assertTrue(service.receiveWorkerResult(new ResultPayload("t-2", Map.of("B", 1, "C", 2))));
            DegreeMap degrees = job.completion.get(1, TimeUnit.SECONDS);
            assertEquals(Map.of("A", 2, "B", 2, "C", 2), degrees);
        } finally {
            service.shutdown();
        }
    }

    /**
     * Résultats reçus en même temps (un thread HTTP par Worker) : le calcul ne doit se terminer
     * qu'une fois TOUS les degrés ajoutés. Avant correction, la tâche était marquée finie avant
     * l'ajout de ses degrés, et le Master pouvait renvoyer un résultat incomplet (vu sur la CI).
     */
    @Test
    void resultatsSimultanes_aucunDegrePerdu() throws Exception {
        MasterWorkerService service = new MasterWorkerService(1, 1, "http://localhost:{port}", new ObjectMapper());
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        try {
            for (int round = 0; round < 300; round++) {
                int tasks = 16;
                Set<String> ids = new java.util.HashSet<>();
                for (int t = 0; t < tasks; t++) ids.add("r" + round + "-" + t);
                var job = service.openJob("job" + round, ids);
                var go = new java.util.concurrent.CountDownLatch(1);
                for (String id : ids) {
                    pool.submit(() -> {
                        go.await();
                        return service.receiveWorkerResult(new ResultPayload(id, Map.of("x", 1, "y", 2)));
                    });
                }
                go.countDown();
                DegreeMap degrees = job.completion.get(5, TimeUnit.SECONDS);
                assertEquals(Map.of("x", tasks, "y", 2 * tasks), degrees, "tour " + round);
            }
        } finally {
            pool.shutdownNow();
            service.shutdown();
        }
    }

    /** Bout en bout, en HTTP : le résultat est le même que le calcul sur une seule machine. */
    @Test
    void calculReparti_memeResultatQueLeCalculLocal() throws Exception {
        var graph = GraphGenerator.random(200, 1000, 42);
        try (LocalCluster cluster = new LocalCluster(4)) {
            assertEquals(GraphDegreePartitioner.computeLocalDegrees(graph.nodes(), graph.edges()),
                    cluster.compute(graph.nodes(), graph.edges()));
        }
    }

    /** Un Worker tombé : sa tâche est renvoyée au Worker suivant et le calcul aboutit quand même. */
    @Test
    void workerTombe_laTacheEstRelanceeSurUnAutreWorker() throws Exception {
        var graph = GraphGenerator.random(100, 400, 7);
        try (LocalCluster cluster = new LocalCluster(2)) {
            cluster.addDeadWorkerFirst();   // 3 partitions, dont une envoyée d'abord au Worker mort
            assertEquals(GraphDegreePartitioner.computeLocalDegrees(graph.nodes(), graph.edges()),
                    cluster.compute(graph.nodes(), graph.edges()));
        }
    }
}
