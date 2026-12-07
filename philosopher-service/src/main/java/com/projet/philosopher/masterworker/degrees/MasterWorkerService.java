package com.projet.philosopher.masterworker.degrees;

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
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class MasterWorkerService {

    private static final Logger log = LoggerFactory.getLogger(MasterWorkerService.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final long HTTP_TIMEOUT_MS = 2000;
    private static final long TASK_TIMEOUT_MS = 2000;
    /** Le Master attend au moins le temps de toutes les relances : MAX_ATTEMPTS × (envoi + attente du résultat), plus une marge. */
    static final long JOB_TIMEOUT_MS = MAX_ATTEMPTS * (HTTP_TIMEOUT_MS + TASK_TIMEOUT_MS) + 1000;

    private final int philoId;
    private final int philoCount;
    private final String peersUrlTemplate;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ExecutorService executor;
    private final Map<String, ActiveJob> activeJobs = new ConcurrentHashMap<>();

    static final class ActiveJob {
        final Set<String> expectedTaskIds;
        final Set<String> completedTaskIds = ConcurrentHashMap.newKeySet();
        final Map<String, Integer> mergedDegrees = new ConcurrentHashMap<>();
        final CompletableFuture<DegreeMap> completion = new CompletableFuture<>();

        ActiveJob(Set<String> expectedTaskIds) {
            this.expectedTaskIds = expectedTaskIds;
        }
    }

    public MasterWorkerService(
            @Value("${PHILO_ID:1}") int philoId,
            @Value("${PHILO_COUNT:5}") int philoCount,
            @Value("${PEERS_URL_TEMPLATE:http://philosopher-{index}:8081}") String peersUrlTemplate,
            ObjectMapper objectMapper
    ) {
        this.philoId = philoId;
        this.philoCount = philoCount;
        this.peersUrlTemplate = peersUrlTemplate;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
        this.executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "master-worker-pool");
            t.setDaemon(true);
            return t;
        });
    }

    public void submitWorkerTask(TaskPayload task) {
        executor.submit(() -> {
            try {
                log.info("[philosopher-service] philoId={} event=WORKER_TASK_START taskId={} partition={}",
                        philoId, task.taskId(), task.partition());
                Map<String, Integer> localDegrees =
                        GraphDegreePartitioner.computeLocalDegrees(task.nodes(), task.edges());
                ResultPayload result = new ResultPayload(task.taskId(), localDegrees);
                String targetUrl = (task.masterUrl() != null && !task.masterUrl().isBlank())
                        ? task.masterUrl()
                        : peerBaseUrl(philoId);
                postJsonWithRetry(targetUrl + "/results", result);
                log.info("[philosopher-service] philoId={} event=WORKER_TASK_DONE taskId={}",
                        philoId, task.taskId());
            } catch (Exception e) {
                log.warn("[philosopher-service] philoId={} event=WORKER_TASK_ERROR taskId={} msg={}",
                        philoId, task.taskId(), e.getMessage());
            }
        });
    }

    public boolean receiveWorkerResult(ResultPayload result) {
        if (result == null || result.taskId() == null) {
            return false;
        }
        for (ActiveJob job : activeJobs.values()) {
            if (job.expectedTaskIds.contains(result.taskId())) {
                // Un seul résultat à la fois par calcul : « marquer la tâche finie + ajouter ses degrés +
                // tester si tout est fini » doit être indivisible. Sinon un autre thread peut voir toutes les
                // tâches finies et renvoyer le résultat avant que ces degrés-ci soient ajoutés.
                synchronized (job) {
                    if (!job.completedTaskIds.add(result.taskId())) {
                        log.info("[philosopher-service] philoId={} event=DUPLICATE_RESULT_IGNORED taskId={}",
                                philoId, result.taskId());
                        return false;
                    }
                    if (result.degrees() != null) {
                        result.degrees().forEach((node, deg) ->
                                job.mergedDegrees.merge(node, deg, Integer::sum));
                    }
                    if (job.completedTaskIds.size() == job.expectedTaskIds.size()) {
                        DegreeMap out = new DegreeMap();
                        out.putAll(job.mergedDegrees);
                        job.completion.complete(out);
                    }
                }
                return true;
            }
        }
        return false;
    }

    public DegreeMap computeGraphDegrees(GraphComputeRequest request) throws Exception {
        return computeGraphDegrees(request, resolveWorkerUrls(), peerBaseUrl(philoId));
    }

    /**
     * Le Master découpe le graphe (une partition par Worker), envoie les tâches, puis attend les résultats.
     * Si un Worker ne répond pas (refus de connexion ou pas de résultat dans TASK_TIMEOUT_MS), la tâche
     * est renvoyée au Worker suivant, jusqu'à MAX_ATTEMPTS Workers différents (s'il y en a assez).
     * Un résultat arrivé en double (premier Worker lent mais vivant) est ignoré grâce au taskId.
     */
    DegreeMap computeGraphDegrees(GraphComputeRequest request, List<String> workerUrls, String masterUrl) throws Exception {
        if (workerUrls.isEmpty()) {
            DegreeMap out = new DegreeMap();
            out.putAll(GraphDegreePartitioner.computeLocalDegrees(request.nodes(), request.edges()));
            return out;
        }

        List<GraphDegreePartitioner.PartitionSlice> slices =
                GraphDegreePartitioner.partition(request.nodes(), request.edges(), workerUrls.size());

        String jobId = UUID.randomUUID().toString().substring(0, 8);
        List<TaskPayload> tasks = new ArrayList<>();
        for (GraphDegreePartitioner.PartitionSlice slice : slices) {
            tasks.add(new TaskPayload("t-" + jobId + "-" + slice.partition(), slice.partition(),
                    slice.nodes(), slice.edges(), masterUrl));
        }
        Set<String> taskIds = new java.util.LinkedHashSet<>();
        tasks.forEach(t -> taskIds.add(t.taskId()));
        ActiveJob job = openJob(jobId, taskIds);

        try {
            log.info("[philosopher-service] philoId={} event=MASTER_JOB_START jobId={} workers={}",
                    philoId, jobId, workerUrls.size());
            for (int i = 0; i < tasks.size(); i++) {
                int first = i;
                TaskPayload task = tasks.get(i);
                executor.submit(() -> dispatchWithFailover(job, workerUrls, first, task));
            }
            DegreeMap result = job.completion.get(JOB_TIMEOUT_MS, TimeUnit.MILLISECONDS);
            log.info("[philosopher-service] philoId={} event=MASTER_JOB_DONE jobId={} nodes={}",
                    philoId, jobId, result.size());
            return result;
        } finally {
            activeJobs.remove(jobId);
        }
    }

    /** Enregistre un calcul en cours : ses tâches attendues et l'endroit où fusionner les résultats. */
    ActiveJob openJob(String jobId, Set<String> taskIds) {
        ActiveJob job = new ActiveJob(Set.copyOf(taskIds));
        activeJobs.put(jobId, job);
        return job;
    }

    private void dispatchWithFailover(ActiveJob job, List<String> workerUrls, int firstWorker, TaskPayload task) {
        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            if (job.completedTaskIds.contains(task.taskId()) || job.completion.isDone()) {
                return;
            }
            String workerUrl = workerUrls.get((firstWorker + attempt) % workerUrls.size());
            try {
                postJson(workerUrl + "/tasks", task);
                long deadline = System.currentTimeMillis() + TASK_TIMEOUT_MS;
                while (System.currentTimeMillis() < deadline) {
                    if (job.completedTaskIds.contains(task.taskId()) || job.completion.isDone()) {
                        return;
                    }
                    Thread.sleep(10);
                }
                log.warn("[philosopher-service] philoId={} event=MASTER_TASK_TIMEOUT taskId={} worker={} attempt={}",
                        philoId, task.taskId(), workerUrl, attempt + 1);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("[philosopher-service] philoId={} event=MASTER_WORKER_DOWN taskId={} worker={} attempt={} msg={}",
                        philoId, task.taskId(), workerUrl, attempt + 1, e.getMessage());
            }
        }
        if (!job.completedTaskIds.contains(task.taskId())) {
            job.completion.completeExceptionally(
                    new TimeoutException("Aucun Worker n'a rendu la tâche " + task.taskId()));
        }
    }

    /** Un seul envoi : en cas d'échec, c'est dispatchWithFailover qui passe au Worker suivant. */
    private void postJson(String url, Object body) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofMillis(HTTP_TIMEOUT_MS))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(objectMapper.writeValueAsString(body)))
                .build();
        HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
        if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + resp.statusCode() + " sur " + url);
        }
    }

    private void postJsonWithRetry(String url, Object body) throws Exception {
        String json = objectMapper.writeValueAsString(body);
        Exception lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofMillis(HTTP_TIMEOUT_MS))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(json))
                        .build();
                HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
                if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                    return;
                }
                lastError = new IllegalStateException("HTTP " + resp.statusCode() + " sur " + url);
            } catch (Exception e) {
                lastError = e;
            }
            if (attempt < MAX_ATTEMPTS) {
                Thread.sleep(100L * attempt);
            }
        }
        throw lastError;
    }

    private List<String> resolveWorkerUrls() {
        List<String> urls = new ArrayList<>();
        for (int id = 1; id <= philoCount; id++) {
            if (id != philoId) {
                urls.add(peerBaseUrl(id));
            }
        }
        return urls;
    }

    private String peerBaseUrl(int id1Based) {
        int index = id1Based - 1;
        int port = 8081 + index;
        return peersUrlTemplate
                .replace("{index}", String.valueOf(index))
                .replace("{id}", String.valueOf(id1Based))
                .replace("{port}", String.valueOf(port));
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}