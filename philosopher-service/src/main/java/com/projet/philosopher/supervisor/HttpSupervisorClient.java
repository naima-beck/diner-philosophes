package com.projet.philosopher.supervisor;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/** Client HTTP du superviseur (CONTRACT.md §4). Timeout de 2 s, comme le reste du projet. */
public class HttpSupervisorClient implements SupervisorClient {

    private static final Logger log = LoggerFactory.getLogger(HttpSupervisorClient.class);

    private final int philoId;
    private final RestClient client;

    public HttpSupervisorClient(String supervisorUrl, int philoId) {
        this.philoId = philoId;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2000);
        factory.setReadTimeout(2000);
        this.client = RestClient.builder().baseUrl(supervisorUrl).requestFactory(factory).build();
    }

    @Override
    public boolean acquire(int forkId) {
        return granted("/forks/" + forkId + "/acquire", Map.of("philoId", philoId));
    }

    @Override
    public boolean acquireBoth(List<Integer> forks) {
        return granted("/forks/acquire-both", Map.of("philoId", philoId, "forks", forks));
    }

    @Override
    public void release(int forkId) {
        try {
            client.post().uri("/forks/" + forkId + "/release")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("philoId", philoId))
                    .retrieve()
                    .toBodilessEntity();
        } catch (HttpClientErrorException.Forbidden notMine) {
            // fourchette déjà rendue ou jamais obtenue : rien à faire
        } catch (Exception e) {
            log.warn("[philosopher-service] philoId={} fork={} release impossible : {}", philoId, forkId, e.getMessage());
        }
    }

    /** 200 {"granted": true} = accordé ; 409 = refusé ; erreur réseau = refusé (on réessaiera). */
    private boolean granted(String uri, Map<String, Object> body) {
        try {
            Map<?, ?> res = client.post().uri(uri)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(Map.class);
            return res != null && Boolean.TRUE.equals(res.get("granted"));
        } catch (HttpClientErrorException.Conflict refused) {
            return false;
        } catch (Exception e) {
            log.warn("[philosopher-service] philoId={} superviseur injoignable ({}) : {}", philoId, uri, e.getMessage());
            return false;
        }
    }
}
