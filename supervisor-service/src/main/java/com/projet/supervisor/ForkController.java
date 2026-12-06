package com.projet.supervisor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Le superviseur détient l'état des N fourchettes (CONTRACT.md §4).
 *
 * Section critique : chaque route lit puis modifie {@code holders}. Sans protection, deux requêtes
 * simultanées pourraient lire « libre » toutes les deux et accorder la même fourchette deux fois.
 * Toutes les méthodes sont donc {@code synchronized} sur le contrôleur (un seul bean Spring) :
 * une requête à la fois touche à l'état.
 *
 * Pourquoi synchronized plutôt que ReentrantLock : la section critique est courte, ne fait aucune
 * entrée-sortie et ne doit jamais attendre (une fourchette prise renvoie 409 tout de suite). On n'a
 * besoin ni de tryLock avec délai, ni d'équité, ni de conditions : synchronized suffit, et il ne
 * peut pas être oublié dans un chemin d'erreur (pas de unlock à écrire dans un finally).
 */
@RestController
@RequestMapping("/forks")
public class ForkController {

    private static final Logger log = LoggerFactory.getLogger(ForkController.class);

    private final int philoCount;
    /** forkId → philoId du détenteur ; une fourchette absente est libre. Protégée par synchronized. */
    private final Map<Integer, Integer> holders = new HashMap<>();

    public ForkController(@Value("${philo.count:5}") int philoCount) {
        this.philoCount = philoCount;
    }

    @GetMapping
    public synchronized List<Map<String, Object>> getAllForks() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (int i = 0; i < philoCount; i++) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", i);
            item.put("holder", holders.get(i));
            list.add(item);
        }
        return list;
    }

    /**
     * §3.2 : les deux fourchettes d'un coup, tout ou rien. Corps : {"philoId": 2, "forks": [1, 2]}.
     * Vérifier puis réserver se fait dans la même section critique : aucune autre requête ne peut
     * prendre une des deux fourchettes entre la vérification et la réservation.
     */
    @PostMapping("/acquire-both")
    public synchronized ResponseEntity<Map<String, Object>> acquireBoth(@RequestBody Map<String, Object> body) {
        Integer philoId = intOrNull(body.get("philoId"));
        List<Integer> forks = forksOrNull(body.get("forks"));
        if (philoId == null || forks == null || forks.size() != 2
                || forks.get(0).equals(forks.get(1)) || !validFork(forks.get(0)) || !validFork(forks.get(1))) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "Corps attendu : {\"philoId\": p, \"forks\": [a, b]}, a ≠ b, entre 0 et " + (philoCount - 1)));
        }

        for (int fork : forks) {
            Integer holder = holders.get(fork);
            if (holder != null && holder != philoId.intValue()) {
                log.debug("[supervisor-service] philoId={} forks={} event=REFUSED_BOTH holder={}", philoId, forks, holder);
                return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("granted", false, "holder", holder));
            }
        }
        for (int fork : forks) {
            holders.put(fork, philoId);
        }
        log.info("[supervisor-service] philoId={} forks={} event=ACQUIRED_BOTH", philoId, forks);
        return ResponseEntity.ok(Map.of("granted", true));
    }

    /** §2 : une fourchette. Le superviseur naïf ne vérifie rien d'autre que « est-elle libre ? ». */
    @PostMapping("/{forkId}/acquire")
    public synchronized ResponseEntity<Map<String, Object>> acquire(@PathVariable("forkId") int forkId,
                                                                    @RequestBody Map<String, Object> body) {
        Integer philoId = intOrNull(body.get("philoId"));
        if (!validFork(forkId) || philoId == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Paramètres invalides"));
        }
        Integer holder = holders.get(forkId);
        if (holder == null || holder.equals(philoId)) {
            holders.put(forkId, philoId);
            log.info("[supervisor-service] philoId={} fork={} event=ACQUIRED", philoId, forkId);
            return ResponseEntity.ok(Map.of("granted", true));
        }
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("granted", false, "holder", holder));
    }

    @PostMapping("/{forkId}/release")
    public synchronized ResponseEntity<Map<String, Object>> release(@PathVariable("forkId") int forkId,
                                                                    @RequestBody Map<String, Object> body) {
        Integer philoId = intOrNull(body.get("philoId"));
        if (!validFork(forkId) || philoId == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Paramètres invalides"));
        }
        if (!philoId.equals(holders.get(forkId))) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Fourchette " + forkId + " non détenue par philoId=" + philoId));
        }
        holders.remove(forkId);
        log.info("[supervisor-service] philoId={} fork={} event=RELEASED", philoId, forkId);
        return ResponseEntity.ok(Map.of("released", true));
    }

    private boolean validFork(int forkId) {
        return forkId >= 0 && forkId < philoCount;
    }

    private static Integer intOrNull(Object value) {
        return value instanceof Number n ? n.intValue() : null;
    }

    private static List<Integer> forksOrNull(Object value) {
        if (!(value instanceof List<?> list)) return null;
        List<Integer> out = new ArrayList<>();
        for (Object o : list) {
            if (!(o instanceof Number n)) return null;
            out.add(n.intValue());
        }
        return out;
    }
}
