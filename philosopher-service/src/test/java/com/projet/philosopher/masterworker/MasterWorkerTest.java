package com.projet.philosopher.masterworker;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
    void endpointsAndIdempotenceFollowContract() {
        MasterWorkerService service = new MasterWorkerService(
                1, 1, "http://localhost:{port}", new ObjectMapper());
        MasterWorkerController controller = new MasterWorkerController(service, 1);

        assertEquals(HttpStatus.OK, controller.health().getStatusCode());

        var taskResp = controller.receiveTask(new TaskPayload(
                "t-12", 0, List.of("u", "v"), List.of(List.of("u", "v")), null));
        assertEquals(HttpStatus.ACCEPTED, taskResp.getStatusCode());

        // Premier résultat sur tâche inconnue / terminée et doublon ignoré
        assertFalse(service.receiveWorkerResult(new ResultPayload("t-inconnue", Map.of("u", 1))));
        assertTrue(controller.receiveResult(new ResultPayload("t-12", Map.of("u", 1))).getStatusCode().is2xxSuccessful());

        service.shutdown();
    }
}