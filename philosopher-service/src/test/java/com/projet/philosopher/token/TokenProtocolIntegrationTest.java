package com.projet.philosopher.token;

import com.projet.philosopher.PhilosopherServiceApplication;
import com.projet.philosopher.events.KafkaProtocolEvents;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.projet.philosopher.PhilosopherServiceApplication;
import org.apache.kafka.clients.admin.AdminClient;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.ConfluentKafkaContainer;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * §4.2 du sujet : test d'intégration de plusieurs microservices philosophes.
 *
 * 3 vrais philosophes Spring Boot (mode token), chacun sur son port, qui se parlent en HTTP (/protocol/*),
 * et un vrai Kafka lancé dans Docker par Testcontainers : les commandes START / STOP / RESET passent par
 * Kafka exactement comme en production, et le test lit les événements HUNGRY / EATING / DONE publiés.
 *
 * Avec 3 philosophes, chaque paire partage une fourchette : aucun repas ne peut en chevaucher un autre.
 * Les 3 philosophes tournent dans la même JVM, donc les horodatages des événements sont comparables :
 * on vérifie l'exclusion mutuelle sur le temps réel, pas seulement sur l'ordre des messages.
 *
 * Ignoré si Docker n'est pas disponible.
 */
@Testcontainers(disabledWithoutDocker = true)
class TokenProtocolIntegrationTest {

    private static final int N = 3;

    @Container
    static final ConfluentKafkaContainer KAFKA = new ConfluentKafkaContainer("confluentinc/cp-kafka:7.6.1");

    private static final List<ConfigurableApplicationContext> philosophers = new ArrayList<>();
    private static final ObjectMapper mapper = new ObjectMapper();
    private static final HttpClient http = HttpClient.newHttpClient();
    private static int basePort;

    /** Port de base multiple de 10 dont les N ports suivants sont libres : URL = http://127.0.0.1:{base/10}{index}. */
    private static int freeBasePort() throws IOException {
        for (int base = 27180; base < 65000; base += 1010) {
            boolean free = true;
            for (int i = 0; i < N && free; i++) {
                try (ServerSocket ignored = new ServerSocket(base + i)) {
                    // libre
                } catch (IOException e) {
                    free = false;
                }
            }
            if (free) return base;
        }
        throw new IOException("aucun port libre");
    }

    @BeforeAll
    static void startPhilosophers() throws Exception {
        // Comme en production (KafkaTopicsConfig du moniteur) : topics créés avant les philosophes
        try (AdminClient admin = AdminClient.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers()))) {
            admin.createTopics(List.of(new NewTopic(KafkaProtocolEvents.TOPIC, 3, (short) 1),
                    new NewTopic("philosopher-commands", 1, (short) 1))).all().get();
        }
        basePort = freeBasePort();
        String template = "http://127.0.0.1:" + (basePort / 10) + "{index}";
        for (int p = 1; p <= N; p++) {
            // Arguments de ligne de commande : prioritaires sur application.yml (port 8081)
            philosophers.add(new SpringApplicationBuilder(PhilosopherServiceApplication.class).run(
                    "--server.port=" + (basePort + p - 1),
                    "--philo.id=" + p,
                    "--philo.count=" + N,
                    "--philosopher.mode=token",
                    "--peers.url.template=" + template,
                    "--spring.kafka.bootstrap-servers=" + KAFKA.getBootstrapServers(),
                    "--philosopher.think.min-ms=20", "--philosopher.think.max-ms=80",
                    "--philosopher.eat.min-ms=20", "--philosopher.eat.max-ms=80"
            ));
        }
    }

    @AfterAll
    static void stopPhilosophers() {
        philosophers.forEach(ConfigurableApplicationContext::close);
    }

    private static void command(String json) {
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(props)) {
            producer.send(new ProducerRecord<>("philosopher-commands", "all", json));
        }
    }

    private static JsonNode state(int philoId) throws Exception {
        HttpResponse<String> r = http.send(HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + (basePort + philoId - 1) + "/protocol/state")).build(),
                HttpResponse.BodyHandlers.ofString());
        return mapper.readTree(r.body());
    }

    /** Tous les événements publiés sur philosopher-events pendant durationMs. */
    private static List<JsonNode> readEvents(long durationMs) throws Exception {
        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, KAFKA.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "test-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        List<JsonNode> events = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props)) {
            consumer.subscribe(List.of(KafkaProtocolEvents.TOPIC));
            long end = System.currentTimeMillis() + durationMs;
            while (System.currentTimeMillis() < end) {
                for (ConsumerRecord<String, String> rec : consumer.poll(Duration.ofMillis(200))) {
                    events.add(mapper.readTree(rec.value()));
                }
            }
        }
        return events;
    }

    record Meal(int philo, Instant start, Instant end, List<Integer> forks) {
    }

    @Test
    void troisPhilosophes_diffusionTransfertDesJetonsEtExclusionMutuelle() throws Exception {
        command("{\"command\":\"START\"}");
        List<JsonNode> events = readEvents(15_000);
        command("{\"command\":\"STOP\"}");

        // 0. Format JSON de chaque événement (CONTRACT.md §2.1) : exactement ces champs, avec ces types
        assertTrue(events.size() > 0);
        for (JsonNode e : events) {
            List<String> fields = new ArrayList<>();
            e.fieldNames().forEachRemaining(fields::add);
            assertEquals(List.of("philoId", "event", "clock", "timestamp", "heldForks"), fields, "champs de " + e);
            assertTrue(e.get("philoId").isInt() && e.get("clock").isIntegralNumber(), "types de " + e);
            assertTrue(List.of("HUNGRY", "EATING", "DONE").contains(e.get("event").asText()), "event de " + e);
            assertTrue(e.get("timestamp").asText().matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z"),
                    "timestamp UTC ISO 8601 avec millisecondes : " + e);
            assertTrue(e.get("heldForks").isArray(), "heldForks doit être un tableau : " + e);
            int expectedForks = e.get("event").asText().equals("EATING") ? 2 : 0;
            assertEquals(expectedForks, e.get("heldForks").size(), "heldForks de " + e);
        }

        // 1. Cycle strict par philosophe, horloge de Lamport croissante, EATING avec les deux bonnes fourchettes
        Map<Integer, List<JsonNode>> byPhilo = new HashMap<>();
        for (JsonNode e : events) byPhilo.computeIfAbsent(e.get("philoId").asInt(), k -> new ArrayList<>()).add(e);
        List<Meal> meals = new ArrayList<>();
        for (int p = 1; p <= N; p++) {
            List<JsonNode> mine = byPhilo.getOrDefault(p, List.of());
            List<Integer> wanted = List.of(Math.floorMod(p - 2, N), p - 1);
            String[] cycle = {"HUNGRY", "EATING", "DONE"};
            long lastClock = 0;
            Instant eatingAt = null;
            for (int i = 0; i < mine.size(); i++) {
                JsonNode e = mine.get(i);
                assertEquals(cycle[i % 3], e.get("event").asText(), "philosophe " + p + ", événement " + i);
                assertTrue(e.get("clock").asLong() > lastClock, "horloge non croissante pour " + p);
                lastClock = e.get("clock").asLong();
                Instant ts = Instant.parse(e.get("timestamp").asText());
                if (e.get("event").asText().equals("EATING")) {
                    List<Integer> forks = new ArrayList<>();
                    e.get("heldForks").forEach(f -> forks.add(f.asInt()));
                    assertEquals(wanted, forks, "fourchettes du philosophe " + p);
                    eatingAt = ts;
                } else if (e.get("event").asText().equals("DONE")) {
                    meals.add(new Meal(p, eatingAt, ts, wanted));
                }
            }
            int philo = p;
            assertTrue(meals.stream().filter(m -> m.philo() == philo).count() >= 5,
                    "le philosophe " + p + " doit manger plusieurs fois (diffusion et transfert des jetons)");
        }

        // 2. Exclusion mutuelle en temps réel : deux repas qui partagent une fourchette ne se chevauchent jamais
        for (Meal a : meals) {
            for (Meal b : meals) {
                if (a.philo() < b.philo() && a.forks().stream().anyMatch(b.forks()::contains)
                        && a.start().isBefore(b.end()) && b.start().isBefore(a.end())) {
                    fail("repas simultanés avec une fourchette commune : " + a + " et " + b);
                }
            }
        }

        // 3. Après STOP, au repos : chaque jeton existe exactement une fois (ni perdu, ni dupliqué)
        assertTokensAtRest();

        // 4. RESET par Kafka : chaque philosophe p retrouve le jeton de la fourchette p-1
        command("{\"command\":\"RESET\",\"gen\":1}");
        long deadline = System.currentTimeMillis() + 15_000;
        boolean reset = false;
        while (!reset && System.currentTimeMillis() < deadline) {
            reset = true;
            for (int p = 1; p <= N; p++) {
                JsonNode s = state(p);
                reset &= s.get("clock").asLong() == 0 && s.get("tokens").size() == 1 && s.get("tokens").get(0).asInt() == p - 1;
            }
            Thread.sleep(200);
        }
        assertTrue(reset, "après RESET, chaque philosophe doit retrouver son jeton de départ");
    }

    private void assertTokensAtRest() throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        String last = "";
        while (System.currentTimeMillis() < deadline) {
            int[] owners = new int[N];
            boolean allThinking = true;
            for (int p = 1; p <= N; p++) {
                JsonNode s = state(p);
                allThinking &= s.get("state").asText().equals("PENSER");
                for (JsonNode t : s.get("tokens")) owners[t.asInt()]++;
            }
            last = java.util.Arrays.toString(owners);
            if (allThinking && java.util.Arrays.stream(owners).allMatch(c -> c == 1)) return;
            Thread.sleep(200);
        }
        fail("au repos, chaque jeton doit être détenu exactement une fois ; détenteurs par fourchette = " + last);
    }
}
