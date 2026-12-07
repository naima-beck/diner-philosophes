package com.projet.philosopher.masterworker.reachability;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Accessibilité (§5) : route du Master et routes des Workers (CONTRACT.md §6). */
@RestController
public class ReachabilityController {

    private final ReachabilityService service;

    public ReachabilityController(ReachabilityService service) {
        this.service = service;
    }

    /** Le philosophe appelé devient Master. */
    @PostMapping("/graph/reachable")
    public ResponseEntity<Object> reachable(@RequestBody ReachabilityService.Request request) {
        try {
            return ResponseEntity.ok(service.reachable(request));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("error", String.valueOf(e.getMessage())));
        }
    }

    @PostMapping("/graph/reach/load")
    public ResponseEntity<Void> load(@RequestBody ReachabilityService.Load load) {
        service.load(load);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/graph/reach/expand")
    public ResponseEntity<Object> expand(@RequestBody ReachabilityService.Expand expand) {
        try {
            return ResponseEntity.ok(service.expand(expand));
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/graph/reach/drop")
    public ResponseEntity<Void> drop(@RequestBody Map<String, String> body) {
        service.drop(body.getOrDefault("jobId", ""));
        return ResponseEntity.ok().build();
    }
}
