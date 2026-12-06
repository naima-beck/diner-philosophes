package com.projet.philosopher.masterworker;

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
    private static final long TASK_TIMEOUT_MS = 2000;

    private final int philoId;
    private final int philoCount;
    private final String peersUrlTemplate;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final ExecutorService executor;
    private final Map<String, ActiveJob> activeJobs = new ConcurrentHashMap<>();

    private static final class ActiveJob {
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
                return true;
            }
        }
        return false;
    }

    public DegreeMap computeGraphDegrees(GraphComputeRequest request) throws Exception {
        List<String> workerUrls = resolveWorkerUrls();
        if (workerUrls.isEmpty()) {
            DegreeMap out = new DegreeMap();
            out.putAll(GraphDegreePartitioner.computeLocalDegrees(request.nodes(), request.edges()));
            return out;
        }

        List<GraphDegreePartitioner.PartitionSlice> slices =
                GraphDegreePartitioner.partition(request.nodes(), request.edges(), workerUrls.size());

        String jobId = UUID.randomUUID().toString().substring(0, 8);
        String myUrl = peerBaseUrl(philoId);
        Map<String, TaskPayload> tasksById = new DegreeMapPlaceholder();
        Map<String, String> workerByTaskId = new java.util.LinkedHashMap<>();

        for (int i = 0; i < slices.size(); i++) {
            GraphDegreePartitioner.PartitionSlice slice = slices.get(i);
            String taskId = "t-" + jobId + "-" + slice.partition();
            TaskPayload payload = new TaskPayload(
                    taskId,
                    slice.partition(),
                    slice.nodes(),
                    slice.edges(),
                    myUrl
            );
            tasksById.put(taskId, payload);
            workerByTaskId.put(taskId, workerUrls.get(i));
        }

        ActiveJob job = new ActiveJob(Set.copyOf(tasksById.keySet()));
        activeJobs.put(jobId, job);

        try {
            log.info("[philosopher-service] philoId={} event=MASTER_JOB_START jobId={} workers={}",
                    philoId, jobId, workerUrls.size());
            for (Map.Entry<String, TaskPayload> entry : tasksById.entrySet()) {
                String taskId = entry.getKey();
                String workerUrl = workerByTaskId.get(taskId);
                executor.submit(() -> dispatchWithTimeoutRetry(job, workerUrl, entry.getValue()));
            }

            DegreeMap result = job.completion.get(
                    TASK_TIMEOUT_MS * (MAX_ATTEMPTS + 1), TimeUnit.MILLISECONDS);
            log.info("[philosopher-service] philoId={} event=MASTER_JOB_DONE jobId={} nodes={}",
                    philoId, jobId, result.size());
            return result;
        } finally {
            activeJobs.remove(jobId);
        }
    }

    private static final class DegreeMapPlaceholder extends java.util.LinkedHashMap<String, TaskPayload> {}

    private void dispatchWithTimeoutRetry(ActiveJob job, String workerUrl, TaskPayload task) {
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            if (job.completedTaskIds.contains(task.taskId()) || job.completion.isDone()) {
                return;
            }
            try {
                postJsonWithRetry(workerUrl + "/tasks", task);
                long deadline = System.currentTimeMillis() + TASK_TIMEOUT_MS;
                while (System.currentTimeMillis() < deadline) {
                    if (job.completedTaskIds.contains(task.taskId()) || job.completion.isDone()) {
                        return;
                    }
                    Thread.sleep(25);
                }
                log.warn("[philosopher-service] philoId={} event=MASTER_TASK_TIMEOUT taskId={} attempt={}",
                        philoId, task.taskId(), attempt);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return;
            } catch (Exception e) {
                log.warn("[philosopher-service] philoId={} event=MASTER_DISPATCH_ERROR taskId={} attempt={} msg={}",
                        philoId, task.taskId(), attempt, e.getMessage());
            }
        }
        if (!job.completedTaskIds.contains(task.taskId())) {
            job.completion.completeExceptionally(
                    new TimeoutException("Aucune réponse pour la tâche " + task.taskId()));
        }
    }

    private void postJsonWithRetry(String url, Object body) throws Exception {
        String json = objectMapper.writeValueAsString(body);
        Exception lastError = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(url))
                        .timeout(Duration.ofSeconds(2))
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