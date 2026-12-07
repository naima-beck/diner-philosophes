package com.projet.philosopher.token.network;

import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Envoi HTTP vers les autres philosophes (CONTRACT.md 5.6). Chaque pair a deux files d'envoi indépendantes :
 *  - "request"  : une place seulement, la plus ancienne est jetée (la demande est de toute façon retransmise toutes les 2 s) ;
 *  - "reliable" : jetons et release, jamais jetés, réessayés jusqu'à réponse 2xx (200, 400, 800 ms puis toutes les 5 s).
 * Un pair lent ou arrêté ne ralentit donc pas les autres. Les méthodes publiques ne bloquent jamais.
 */
public class HttpProtocolPeers implements ProtocolPeers, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(HttpProtocolPeers.class);
    private static final long[] BACKOFF_MS = {200, 400, 800};
    private static final long SLOW_RETRY_MS = 5000;

    private final int me;
    private final String urlTemplate;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
    private final Map<Integer, ExecutorService> requestLane = new HashMap<>();
    private final Map<Integer, ExecutorService> reliableLane = new HashMap<>();
    private volatile long generation;   // change à chaque RESET : les envois en retard sont abandonnés

    public HttpProtocolPeers(int me, int count, String urlTemplate, ObjectMapper mapper) {
        this.me = me;
        this.urlTemplate = urlTemplate;
        this.mapper = mapper;
        for (int q = 1; q <= count; q++) {
            if (q == me) {
                continue;
            }
            final int peer = q;
            requestLane.put(q, new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(1), r -> daemon(r, "req->" + peer), new ThreadPoolExecutor.DiscardOldestPolicy()));
            reliableLane.put(q, new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
                    new LinkedBlockingQueue<>(), r -> daemon(r, "tok->" + peer)));
        }
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, "protocol-" + name);
        t.setDaemon(true);
        return t;
    }

    @Override
    public void sendRequest(int to, RequestMessage message) {
        submit(requestLane.get(to), to, "/protocol/request", message, false);
    }

    @Override
    public void sendToken(int to, TokenMessage message) {
        submit(reliableLane.get(to), to, "/protocol/token", message, true);
    }

    @Override
    public void sendRelease(int to, ReleaseMessage message) {
        submit(reliableLane.get(to), to, "/protocol/release", message, true);
    }

    /** À appeler au RESET : abandonne les envois en attente. */
    public void cancelPending() {
        generation++;
    }

    /** {index} = numéro du pod (philoId - 1). {port} = 8081 + index, pratique pour tourner en local sur une seule machine. */
    String urlOf(int philoId) {
        int index = philoId - 1;
        return urlTemplate.replace("{index}", String.valueOf(index)).replace("{port}", String.valueOf(8081 + index));
    }

    private void submit(ExecutorService lane, int to, String path, Object body, boolean forever) {
        final long gen = generation;
        final String json;
        try {
            json = mapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            log.error("[philosopher-service] philoId={} message non sérialisable {}", me, body, e);
            return;
        }
        lane.execute(() -> sendWithRetry(to, path, json, forever, gen));
    }

    private void sendWithRetry(int to, String path, String json, boolean forever, long gen) {
        for (int attempt = 0; gen == generation; attempt++) {
            if (post(to, path, json)) {
                return;
            }
            long wait;
            if (attempt < BACKOFF_MS.length && (forever || attempt < 2)) {
                wait = BACKOFF_MS[attempt];          // 3 tentatives au total pour une demande
            } else if (forever) {
                wait = SLOW_RETRY_MS;
            } else {
                return;                              // la demande sera retransmise par le planificateur
            }
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** Vrai si le message n'a plus à être renvoyé (2xx, ou 400 : message refusé, inutile d'insister). */
    private boolean post(int to, String path, String json) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(urlOf(to) + path))
                    .timeout(Duration.ofSeconds(2))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            int status = http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            if (status / 100 == 2) {
                return true;
            }
            if (status == 400) {
                log.warn("[philosopher-service] philoId={} {} refusé par le philosophe {} (400) : {}", me, path, to, json);
                return true;
            }
            log.warn("[philosopher-service] philoId={} {} vers {} : HTTP {}", me, path, to, status);
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return true;
        } catch (IOException | RuntimeException e) {
            log.debug("[philosopher-service] philoId={} {} vers {} impossible : {}", me, path, to, e.toString());
            return false;
        }
    }

    @Override
    public void close() {
        requestLane.values().forEach(ExecutorService::shutdownNow);
        reliableLane.values().forEach(ExecutorService::shutdownNow);
    }
}
