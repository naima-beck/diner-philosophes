package com.projet.philosopher.masterworker.degrees;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
public class MasterWorkerController {

    private final MasterWorkerService service;
    private final int philoId;

    public MasterWorkerController(
            MasterWorkerService service,
            @Value("${PHILO_ID:1}") int philoId
    ) {
        this.service = service;
        this.philoId = philoId;
    }

    @PostMapping("/tasks")
    public ResponseEntity<Object> receiveTask(@RequestBody TaskPayload task) {
        if (task == null || task.taskId() == null || task.taskId().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "taskId manquant"));
        }
        service.submitWorkerTask(task);
        return ResponseEntity.accepted().body(Map.of(
                "status", "ACCEPTED",
                "taskId", task.taskId(),
                "workerId", philoId
        ));
    }

    @PostMapping("/results")
    public ResponseEntity<Object> receiveResult(@RequestBody ResultPayload result) {
        if (result == null || result.taskId() == null || result.taskId().isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "taskId manquant"));
        }
        boolean accepted = service.receiveWorkerResult(result);
        return ResponseEntity.ok(Map.of(
                "status", accepted ? "PROCESSED" : "IGNORED_DUPLICATE_OR_UNKNOWN",
                "taskId", result.taskId()
        ));
    }

    @PostMapping("/graph/degrees")
    public ResponseEntity<Object> computeGraphDegrees(@RequestBody GraphComputeRequest request) {
        if (request == null || (request.nodes() == null && request.edges() == null)) {
            return ResponseEntity.badRequest().body(Map.of("error", "Graphe vide ou invalide"));
        }
        try {
            DegreeMap degrees = service.computeGraphDegrees(request);
            return ResponseEntity.ok(Map.of(
                    "masterId", philoId,
                    "degrees", degrees
            ));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/health")
    public ResponseEntity<Object> health() {
        return ResponseEntity.ok(Map.of("status", "UP", "philoId", philoId));
    }
}