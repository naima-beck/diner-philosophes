package com.projet.philosopher.masterworker.reachability;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * §5 du sujet, dernière question : accessibilité dans un graphe orienté, parallélisée en Master-Worker.
 * « Depuis s, quels sommets peut-on atteindre ? » Parcours en largeur PAR NIVEAUX (BFS synchrone).
 *
 * Découpage : l'arête (u, v) va au Worker propriétaire de u (hash de u modulo le nombre de partitions).
 * Chaque Worker garde donc les arêtes SORTANTES de ses sommets, chargées une seule fois (/graph/reach/load).
 *
 * Un tour : le Master envoie à chaque Worker les sommets de la frontière qui lui appartiennent
 * (/graph/reach/expand) ; le Worker renvoie leurs voisins. Le Master retire les sommets déjà visités ;
 * le reste forme la frontière suivante. Fin quand la frontière est vide. Nombre de tours = plus grande
 * distance depuis s, plus un.
 *
 * Correction malgré les pannes : expand est une fonction pure (mêmes sommets -> mêmes voisins), on peut
 * donc la redemander sans risque de double comptage. Si un Worker ne répond pas (refus ou délai de 2 s),
 * sa partition est rechargée sur le Worker suivant ; si aucun ne répond, le Master l'étend lui-même
 * (il a gardé le découpage). Le résultat est toujours exact, seul le temps augmente.
 */
@Service
public class ReachabilityService {

    private static final Logger log = LoggerFactory.getLogger(ReachabilityService.class);
    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(2);

    public record Request(List<String> nodes, List<List<String>> edges, String source) {}

    public record Load(String key, List<List<String>> edges) {}

    public record Expand(String key, List<String> frontier) {}

    public record Neighbors(List<String> neighbors) {}

    public record Result(String source, List<String> reachable, int rounds, int workers, int reassignments) {}

    private final int philoId;
    private final int philoCount;
    private final String peersUrlTemplate;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();
    private final ExecutorService pool = Executors.newCachedThreadPool(r -> {
        Thread t = new Thread(r, "reachability");
        t.setDaemon(true);
        return t;
    });

    /** Côté Worker : partitions chargées, clé = jobId-partition -> sommet -> voisins sortants. */
    private final Map<String, Map<String, List<String>>> stored = new ConcurrentHashMap<>();

    public ReachabilityService(@Value("${PHILO_ID:1}") int philoId,
                               @Value("${PHILO_COUNT:5}") int philoCount,
                               @Value("${PEERS_URL_TEMPLATE:http://philosopher-{index}:8081}") String peersUrlTemplate,
                               ObjectMapper mapper) {
        this.philoId = philoId;
        this.philoCount = philoCount;
        this.peersUrlTemplate = peersUrlTemplate;
        this.mapper = mapper;
    }

    // ------------------------------------------------------------------ côté Worker

    public void load(Load load) {
        stored.put(load.key(), adjacency(load.edges()));
    }

    public Neighbors expand(Expand expand) {
        Map<String, List<String>> adj = stored.get(expand.key());
        if (adj == null) {
            throw new IllegalStateException("partition inconnue : " + expand.key());
        }
        return new Neighbors(neighbors(adj, expand.frontier()));
    }

    public void drop(String jobId) {
        stored.keySet().removeIf(k -> k.startsWith(jobId + "-"));
    }

    // ------------------------------------------------------------------ côté Master

    public Result reachable(Request request) throws Exception {
        List<String> workers = new ArrayList<>();
        for (int id = 1; id <= philoCount; id++) {
            if (id != philoId) workers.add(urlOf(id));
        }
        return reachable(request, workers);
    }

    Result reachable(Request request, List<String> workerUrls) throws Exception {
        validate(request);
        String source = request.source();
        int parts = Math.max(1, workerUrls.size());
        List<List<List<String>>> partitions = new ArrayList<>();
        for (int p = 0; p < parts; p++) partitions.add(new ArrayList<>());
        for (List<String> e : request.edges()) {
            partitions.get(owner(e.get(0), parts)).add(e);
        }

        String jobId = UUID.randomUUID().toString().substring(0, 8);
        int[] assigned = new int[parts];          // partition -> index du Worker, -1 = le Master l'étend lui-même
        Map<Integer, Map<String, List<String>>> localCopies = new HashMap<>();
        AtomicInteger reassignments = new AtomicInteger();
        for (int p = 0; p < parts; p++) {
            assigned[p] = workerUrls.isEmpty() ? -1 : placeOnWorker(jobId, p, partitions.get(p), workerUrls, p, reassignments);
        }

        Set<String> visited = new LinkedHashSet<>(List.of(source));
        List<String> frontier = List.of(source);
        int rounds = 0;
        try {
            while (!frontier.isEmpty()) {
                rounds++;
                Map<Integer, List<String>> byPartition = new HashMap<>();
                for (String v : frontier) byPartition.computeIfAbsent(owner(v, parts), k -> new ArrayList<>()).add(v);

                List<Future<List<String>>> answers = new ArrayList<>();
                for (var entry : byPartition.entrySet()) {
                    int p = entry.getKey();
                    List<String> mine = entry.getValue();
                    answers.add(pool.submit(() -> expandWithFailover(jobId, p, mine, partitions.get(p), workerUrls,
                            assigned, localCopies, reassignments)));
                }
                List<String> next = new ArrayList<>();
                for (Future<List<String>> f : answers) {
                    for (String w : f.get()) {
                        if (visited.add(w)) next.add(w);
                    }
                }
                frontier = next;
            }
        } finally {
            for (String url : new HashSet<>(workerUrls)) {
                pool.submit(() -> post(url + "/graph/reach/drop", Map.of("jobId", jobId)));
            }
        }
        log.info("[philosopher-service] philoId={} event=REACH_DONE jobId={} source={} reachable={} rounds={} reassignments={}",
                philoId, jobId, source, visited.size(), rounds, reassignments.get());
        return new Result(source, List.copyOf(new TreeSet<>(visited)), rounds, workerUrls.size(), reassignments.get());
    }

    /** Charge la partition p sur un Worker, en commençant par startWorker ; -1 si aucun ne répond. */
    private int placeOnWorker(String jobId, int p, List<List<String>> edges, List<String> workerUrls, int startWorker,
                              AtomicInteger reassignments) {
        for (int attempt = 0; attempt < workerUrls.size(); attempt++) {
            int w = (startWorker + attempt) % workerUrls.size();
            if (post(workerUrls.get(w) + "/graph/reach/load", new Load(jobId + "-" + p, edges)) != null) {
                if (attempt > 0) reassignments.incrementAndGet();
                return w;
            }
            log.warn("[philosopher-service] philoId={} event=REACH_WORKER_DOWN partition={} worker={}", philoId, p, workerUrls.get(w));
        }
        reassignments.incrementAndGet();
        return -1;
    }

    private List<String> expandWithFailover(String jobId, int p, List<String> frontier, List<List<String>> edges,
                                            List<String> workerUrls, int[] assigned,
                                            Map<Integer, Map<String, List<String>>> localCopies,
                                            AtomicInteger reassignments) throws Exception {
        int w;
        synchronized (assigned) {
            w = assigned[p];
        }
        if (w >= 0) {
            String body = post(workerUrls.get(w) + "/graph/reach/expand", new Expand(jobId + "-" + p, frontier));
            if (body != null) {
                return mapper.readValue(body, Neighbors.class).neighbors();
            }
            // Le Worker est tombé pendant le calcul : on déplace la partition, puis on redemande (expand est pure)
            log.warn("[philosopher-service] philoId={} event=REACH_WORKER_DOWN partition={} worker={}", philoId, p, workerUrls.get(w));
            reassignments.incrementAndGet();
            int moved = placeOnWorker(jobId, p, edges, workerUrls, (w + 1) % workerUrls.size(), reassignments);
            synchronized (assigned) {
                assigned[p] = moved;
            }
            if (moved >= 0) {
                body = post(workerUrls.get(moved) + "/graph/reach/expand", new Expand(jobId + "-" + p, frontier));
                if (body != null) return mapper.readValue(body, Neighbors.class).neighbors();
                synchronized (assigned) {
                    assigned[p] = -1;
                }
            }
        }
        Map<String, List<String>> adj;
        synchronized (localCopies) {
            adj = localCopies.computeIfAbsent(p, k -> adjacency(edges));
        }
        return neighbors(adj, frontier);
    }

    // ------------------------------------------------------------------ outils

    static int owner(String node, int parts) {
        return Math.floorMod(node.hashCode(), parts);
    }

    private static Map<String, List<String>> adjacency(List<List<String>> edges) {
        Map<String, List<String>> adj = new HashMap<>();
        for (List<String> e : edges) adj.computeIfAbsent(e.get(0), k -> new ArrayList<>()).add(e.get(1));
        return adj;
    }

    private static List<String> neighbors(Map<String, List<String>> adj, List<String> frontier) {
        Set<String> out = new LinkedHashSet<>();
        for (String v : frontier) out.addAll(adj.getOrDefault(v, List.of()));
        return new ArrayList<>(out);
    }

    private static void validate(Request request) {
        if (request == null || request.source() == null || request.source().isBlank()) {
            throw new IllegalArgumentException("source manquante");
        }
        if (request.edges() == null) {
            throw new IllegalArgumentException("edges manquant");
        }
        Set<String> known = new HashSet<>(request.nodes() == null ? List.of() : request.nodes());
        for (List<String> e : request.edges()) {
            if (e == null || e.size() != 2 || e.get(0) == null || e.get(1) == null) {
                throw new IllegalArgumentException("chaque arête doit être [source, cible] : " + e);
            }
            known.add(e.get(0));
            known.add(e.get(1));
        }
        if (!known.contains(request.source())) {
            throw new IllegalArgumentException("source inconnue : " + request.source());
        }
    }

    /** Corps de la réponse si 2xx, sinon null (Worker absent, lent ou en erreur). */
    private String post(String url, Object body) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(HTTP_TIMEOUT)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() / 100 == 2 ? resp.body() : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private String urlOf(int id) {
        int index = id - 1;
        return peersUrlTemplate.replace("{index}", String.valueOf(index))
                .replace("{id}", String.valueOf(id))
                .replace("{port}", String.valueOf(8081 + index));
    }

    @PreDestroy
    public void shutdown() {
        pool.shutdownNow();
    }
}
