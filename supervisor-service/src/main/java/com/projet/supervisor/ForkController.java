package com.projet.supervisor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/forks")
public class ForkController {

    private static final Logger log = LoggerFactory.getLogger(ForkController.class);

    private final int philoCount;
    private final Map<Integer, Integer> holders = new ConcurrentHashMap<>();

    public ForkController(@Value("${philo.count:5}") int philoCount) {
        this.philoCount = philoCount;
    }

    @GetMapping
    public List getAllForks() {
        List list = new ArrayList();
        for (int i = 0; i < philoCount; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", i);
            item.put("holder", holders.get(i));
            list.add(item);
        }
        return list;
    }

    // Acquisition atomique des 2 fourchettes (etape 3 : zero interblocage)
    @PostMapping("/acquire-both")
    public synchronized ResponseEntity acquireBoth(@RequestBody Map<String, Object> body) {
        if (!body.containsKey("philoId") || !body.containsKey("leftFork") || !body.containsKey("rightFork")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Parametres manquants"));
        }
        int philoId = ((Number) body.get("philoId")).intValue();
        int leftFork = ((Number) body.get("leftFork")).intValue();
        int rightFork = ((Number) body.get("rightFork")).intValue();

        Integer leftHolder = holders.get(leftFork);
        Integer rightHolder = holders.get(rightFork);

        boolean leftFree = (leftHolder == null || leftHolder == philoId);
        boolean rightFree = (rightHolder == null || rightHolder == philoId);

        if (leftFree && rightFree) {
            holders.put(leftFork, philoId);
            holders.put(rightFork, philoId);
            log.info("[supervisor-service] philoId={} forks=[{},{}] event=ACQUIRED_BOTH", philoId, leftFork, rightFork);
            return ResponseEntity.ok(Map.of("granted", true));
        } else {
            log.info("[supervisor-service] philoId={} forks=[{},{}] event=REFUSED_BOTH", philoId, leftFork, rightFork);
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("granted", false));
        }
    }

    @PostMapping("/{forkId}/acquire")
    public synchronized ResponseEntity acquire(@PathVariable("forkId") int forkId,
                                               @RequestBody Map<String, Object> body) {
        if (forkId < 0 || forkId >= philoCount || !body.containsKey("philoId")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Parametres invalides"));
        }
        int philoId = ((Number) body.get("philoId")).intValue();

        Integer existing = holders.putIfAbsent(forkId, philoId);
        if (existing == null || existing == philoId) {
            log.info("[supervisor-service] philoId={} fork={} event=ACQUIRED", philoId, forkId);
            return ResponseEntity.ok(Map.of("granted", true));
        } else {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(Map.of("granted", false, "holder", existing));
        }
    }

    @PostMapping("/{forkId}/release")
    public synchronized ResponseEntity release(@PathVariable("forkId") int forkId,
                                               @RequestBody Map<String, Object> body) {
        if (forkId < 0 || forkId >= philoCount || !body.containsKey("philoId")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Parametres invalides"));
        }
        int philoId = ((Number) body.get("philoId")).intValue();

        Integer currentHolder = holders.get(forkId);
        if (currentHolder == null || currentHolder != philoId) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Fourchette non detenue par philoId=" + philoId));
        }
        holders.remove(forkId, philoId);
        log.info("[supervisor-service] philoId={} fork={} event=RELEASED", philoId, forkId);
        return ResponseEntity.ok(Map.of("released", true));
    }
}