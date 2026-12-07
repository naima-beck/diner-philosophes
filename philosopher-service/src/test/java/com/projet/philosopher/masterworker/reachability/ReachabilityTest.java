package com.projet.philosopher.masterworker.reachability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** §5 : accessibilité répartie (parcours en largeur par niveaux), avec de vrais Workers HTTP sur localhost. */
class ReachabilityTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final List<HttpServer> servers = new ArrayList<>();
    private final List<ReachabilityService> services = new ArrayList<>();
    private final ReachabilityService master = service();

    @AfterEach
    void stop() {
        servers.forEach(s -> s.stop(0));
        services.forEach(ReachabilityService::shutdown);
    }

    private ReachabilityService service() {
        ReachabilityService s = new ReachabilityService(1, 1, "unused", MAPPER);
        services.add(s);
        return s;
    }

    /** Un Worker : mêmes routes que philosopher-service. dieAfterLoad : il tombe après avoir reçu sa partition. */
    private String worker(AtomicBoolean dieAfterLoad) throws IOException {
        ReachabilityService w = service();
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/graph/reach/load", ex -> {
            w.load(MAPPER.readValue(ex.getRequestBody(), ReachabilityService.Load.class));
            reply(ex, 200, "");
        });
        server.createContext("/graph/reach/expand", ex -> {
            var expand = MAPPER.readValue(ex.getRequestBody(), ReachabilityService.Expand.class);
            if (dieAfterLoad.get()) {
                reply(ex, 503, "");
                return;
            }
            reply(ex, 200, MAPPER.writeValueAsString(w.expand(expand)));
        });
        server.createContext("/graph/reach/drop", ex -> reply(ex, 200, ""));
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        servers.add(server);
        return "http://localhost:" + server.getAddress().getPort();
    }

    private static void reply(HttpExchange ex, int code, String body) throws IOException {
        byte[] bytes = body.getBytes();
        ex.sendResponseHeaders(code, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) ex.getResponseBody().write(bytes);
        ex.close();
    }

    private List<String> workers(int count) throws IOException {
        List<String> urls = new ArrayList<>();
        for (int i = 0; i < count; i++) urls.add(worker(new AtomicBoolean(false)));
        return urls;
    }

    private static List<List<String>> edges(String... pairs) {
        List<List<String>> out = new ArrayList<>();
        for (String p : pairs) out.add(List.of(p.split(">")));
        return out;
    }

    /** Référence : parcours en largeur sur une seule machine. */
    private static Set<String> localBfs(List<List<String>> edges, String s) {
        Map<String, List<String>> adj = new HashMap<>();
        for (var e : edges) adj.computeIfAbsent(e.get(0), k -> new ArrayList<>()).add(e.get(1));
        Set<String> seen = new TreeSet<>(List.of(s));
        ArrayDeque<String> queue = new ArrayDeque<>(List.of(s));
        while (!queue.isEmpty()) {
            for (String w : adj.getOrDefault(queue.poll(), List.of())) if (seen.add(w)) queue.add(w);
        }
        return seen;
    }

    @Test
    void grapheOriente_leSensDesAretesCompte() throws Exception {
        // a -> b -> c -> e ; d -> a (d n'est pas accessible depuis a) ; f isolé
        var request = new ReachabilityService.Request(List.of("a", "b", "c", "d", "e", "f"),
                edges("a>b", "b>c", "c>e", "d>a"), "a");

        var result = master.reachable(request, workers(3));

        assertEquals(List.of("a", "b", "c", "e"), result.reachable());
        assertEquals(4, result.rounds(), "distance max 3 depuis a, donc 4 tours (le dernier trouve une frontière vide)");
    }

    @Test
    void cyclesEtBoucles_chaqueSommetUneSeuleFois() throws Exception {
        var request = new ReachabilityService.Request(null, edges("a>b", "b>a", "b>b", "b>c", "c>a"), "c");

        var result = master.reachable(request, workers(2));

        assertEquals(List.of("a", "b", "c"), result.reachable());
    }

    @Test
    void grandGrapheAleatoire_memeResultatQuUnParcoursLocal_quelQueSoitLeNombreDeWorkers() throws Exception {
        Random rnd = new Random(42);
        List<List<String>> edges = new ArrayList<>();
        for (int i = 0; i < 3000; i++) edges.add(List.of("n" + rnd.nextInt(1000), "n" + rnd.nextInt(1000)));
        Set<String> expected = localBfs(edges, "n0");

        for (int w : new int[]{1, 2, 4}) {
            var result = master.reachable(new ReachabilityService.Request(null, edges, "n0"), workers(w));
            assertEquals(List.copyOf(expected), result.reachable(), w + " Workers");
        }
    }

    @Test
    void workerQuiTombePendantLeCalcul_resultatToujoursExact() throws Exception {
        Random rnd = new Random(7);
        List<List<String>> edges = new ArrayList<>();
        for (int i = 0; i < 500; i++) edges.add(List.of("n" + rnd.nextInt(200), "n" + rnd.nextInt(200)));
        AtomicBoolean dead = new AtomicBoolean(true);           // reçoit sa partition, puis ne répond plus
        List<String> urls = new ArrayList<>(List.of(worker(dead)));
        urls.addAll(workers(2));

        var result = master.reachable(new ReachabilityService.Request(null, edges, "n0"), urls);

        assertEquals(List.copyOf(localBfs(edges, "n0")), result.reachable());
        assertTrue(result.reassignments() >= 1, "la partition du Worker tombé a été confiée à un autre");
    }

    @Test
    void aucunWorkerJoignable_leMasterCalculeSeul() throws Exception {
        int port;
        try (var s = new java.net.ServerSocket(0)) {
            port = s.getLocalPort();
        }
        var request = new ReachabilityService.Request(null, edges("a>b", "b>c"), "a");

        var result = master.reachable(request, List.of("http://localhost:" + port));

        assertEquals(List.of("a", "b", "c"), result.reachable());
    }

    @Test
    void requetesInvalides_refusees() {
        assertThrows(IllegalArgumentException.class,
                () -> master.reachable(new ReachabilityService.Request(null, edges("a>b"), "z"), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> master.reachable(new ReachabilityService.Request(null, List.of(List.of("a")), "a"), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> master.reachable(new ReachabilityService.Request(null, edges("a>b"), null), List.of()));
    }
}
