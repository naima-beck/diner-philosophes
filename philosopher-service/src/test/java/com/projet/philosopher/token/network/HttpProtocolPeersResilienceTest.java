package com.projet.philosopher.token.network;

import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * §4.4 du sujet : résilience de l'envoi entre philosophes (HttpProtocolPeers, CONTRACT.md 5.6).
 * Les autres philosophes sont de petits serveurs HTTP du JDK dont on contrôle les pannes :
 * arrêt, lenteur (plus longue que le délai de 2 s), refus temporaire (409), refus définitif (400).
 */
class HttpProtocolPeersResilienceTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<Integer, Integer> ports = new HashMap<>();
    private final List<HttpServer> servers = new ArrayList<>();
    /** Corps reçus par chaque faux philosophe, dans l'ordre. */
    private final Map<Integer, List<String>> received = new ConcurrentHashMap<>();
    private HttpProtocolPeers peers;

    @AfterEach
    void stop() {
        if (peers != null) peers.close();
        servers.forEach(s -> s.stop(0));
    }

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    /** Le philosophe 1 envoie ; les philosophes 2..count sont sur des ports libres choisis par le test. */
    private HttpProtocolPeers sender(int count) throws IOException {
        for (int q = 2; q <= count; q++) {
            ports.put(q, freePort());
            received.put(q, new CopyOnWriteArrayList<>());
        }
        return new HttpProtocolPeers(1, count, "unused", mapper) {
            @Override
            String urlOf(int philoId) {
                return "http://127.0.0.1:" + ports.get(philoId);
            }
        };
    }

    /** Démarre le faux philosophe q : chaque requête attend delayMs puis répond status.getAsInt(). */
    private void startPeer(int q, long delayMs, IntSupplier status) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", ports.get(q)), 0);
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.createContext("/protocol/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes());
            try {
                Thread.sleep(delayMs);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            int code = status.getAsInt();
            if (code / 100 == 2) {
                received.get(q).add(exchange.getRequestURI().getPath() + " " + body);
            }
            exchange.sendResponseHeaders(code, -1);
            exchange.close();
        });
        server.start();
        servers.add(server);
    }

    private static boolean waitFor(java.util.function.BooleanSupplier condition, long timeoutMs) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return true;
            Thread.sleep(20);
        }
        return condition.getAsBoolean();
    }

    @Test
    void pairArrete_puisRedemarre_leJetonFinitParArriver() throws Exception {
        peers = sender(2);
        peers.sendToken(2, new TokenMessage(1, 0, 1, 5));

        Thread.sleep(1500);                     // le philosophe 2 est arrêté : 3 essais échouent (200, 400, 800 ms)
        assertTrue(received.get(2).isEmpty());
        startPeer(2, 0, () -> 202);             // il redémarre

        assertTrue(waitFor(() -> received.get(2).size() == 1, 8000), "un jeton n'est jamais perdu : réessai toutes les 5 s");
        assertTrue(received.get(2).get(0).startsWith("/protocol/token"));
    }

    @Test
    void pairLent_neRalentitPasLesAutres() throws Exception {
        peers = sender(3);
        startPeer(2, 3000, () -> 202);          // plus lent que le délai d'envoi de 2 s
        startPeer(3, 0, () -> 202);

        long t0 = System.currentTimeMillis();
        peers.sendToken(2, new TokenMessage(1, 0, 1, 5));
        peers.sendToken(3, new TokenMessage(1, 1, 1, 6));

        assertTrue(waitFor(() -> received.get(3).size() == 1, 1000));
        assertTrue(System.currentTimeMillis() - t0 < 1000, "le philosophe 3 est servi sans attendre le 2");
    }

    @Test
    void refusTemporaire409_reessayeJusquAAcceptation() throws Exception {
        peers = sender(2);
        AtomicInteger calls = new AtomicInteger();
        startPeer(2, 0, () -> calls.incrementAndGet() <= 2 ? 409 : 202);   // RESET pas encore reçu par le 2

        peers.sendRelease(2, new ReleaseMessage(1, 3, 4, 1));

        assertTrue(waitFor(() -> received.get(2).size() == 1, 3000));
        assertEquals(3, calls.get());
    }

    @Test
    void refusDefinitif400_pasDeReessai() throws Exception {
        peers = sender(2);
        AtomicInteger calls = new AtomicInteger();
        startPeer(2, 0, () -> {
            calls.incrementAndGet();
            return 400;
        });

        peers.sendToken(2, new TokenMessage(1, 0, 1, 5));

        Thread.sleep(1500);
        assertEquals(1, calls.get(), "un message invalide ne deviendra pas valide : inutile d'insister");
    }

    @Test
    void reset_abandonneLesEnvoisEnAttente() throws Exception {
        peers = sender(2);
        peers.sendToken(2, new TokenMessage(1, 0, 1, 5));    // philosophe 2 arrêté : l'envoi est en réessai
        Thread.sleep(300);

        peers.cancelPending();                                // RESET
        startPeer(2, 0, () -> 202);

        Thread.sleep(2000);
        assertTrue(received.get(2).isEmpty(), "un jeton d'avant le RESET ne doit pas arriver après");
    }

    @Test
    void demandes_seuleLaPlusRecenteAttendDerriereUnPairLent() throws Exception {
        peers = sender(2);
        startPeer(2, 700, () -> 202);

        for (int ts = 1; ts <= 10; ts++) {
            peers.sendRequest(2, new RequestMessage(1, ts, List.of(4, 0)));
        }

        assertTrue(waitFor(() -> received.get(2).stream().anyMatch(b -> b.contains("\"ts\":10")), 4000));
        assertTrue(received.get(2).size() <= 3,
                "file des demandes à une place : les anciennes sont remplacées, reçues=" + received.get(2).size());
    }
}
