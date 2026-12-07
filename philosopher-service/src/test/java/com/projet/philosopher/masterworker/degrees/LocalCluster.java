package com.projet.philosopher.masterworker.degrees;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;

/**
 * Un Master et des Workers dans la même JVM, reliés par du vrai HTTP sur localhost
 * (mêmes routes /tasks et /results que philosopher-service). Pour les tests et les mesures.
 */
final class LocalCluster implements AutoCloseable {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    final MasterWorkerService master;
    final String masterUrl;
    final List<String> workerUrls = new ArrayList<>();
    private final List<HttpServer> servers = new ArrayList<>();
    private final List<MasterWorkerService> services = new ArrayList<>();

    LocalCluster(int workers) throws IOException {
        master = new MasterWorkerService(1, 1, "http://localhost:{port}", MAPPER);
        services.add(master);
        masterUrl = serve(master);
        for (int w = 0; w < workers; w++) {
            MasterWorkerService worker = new MasterWorkerService(w + 2, 1, "http://localhost:{port}", MAPPER);
            services.add(worker);
            workerUrls.add(serve(worker));
        }
    }

    /** Ajoute en tête une adresse où personne n'écoute : un Worker « tombé ». */
    void addDeadWorkerFirst() throws IOException {
        int port;
        try (var s = new java.net.ServerSocket(0)) {
            port = s.getLocalPort();
        }
        workerUrls.add(0, "http://localhost:" + port);
    }

    DegreeMap compute(List<String> nodes, List<List<String>> edges) throws Exception {
        return master.computeGraphDegrees(new GraphComputeRequest(nodes, edges), workerUrls, masterUrl);
    }

    private String serve(MasterWorkerService service) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/tasks", ex -> {
            TaskPayload task = MAPPER.readValue(ex.getRequestBody(), TaskPayload.class);
            service.submitWorkerTask(task);
            ex.sendResponseHeaders(202, -1);
            ex.close();
        });
        server.createContext("/results", ex -> {
            ResultPayload result = MAPPER.readValue(ex.getRequestBody(), ResultPayload.class);
            service.receiveWorkerResult(result);
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        servers.add(server);
        return "http://localhost:" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        servers.forEach(s -> s.stop(0));
        services.forEach(MasterWorkerService::shutdown);
    }
}
