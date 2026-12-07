package com.projet.philosopher.benchmark;

import com.projet.philosopher.events.ProtocolEvents;
import com.projet.philosopher.supervisor.SupervisorPhilosopherLoop;
import com.projet.philosopher.token.TokenProtocol;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;
import com.projet.philosopher.token.network.ProtocolPeers;
import com.projet.philosopher.zookeeper.ZooKeeperForkClient;

import com.projet.philosopher.events.ProtocolEvents;
import com.projet.philosopher.token.network.ProtocolPeers;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;
import com.projet.philosopher.token.TokenProtocol;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.RetryOneTime;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * §3.4 : comparaison jetons / ZooKeeper dans les MÊMES conditions, sans Docker (mesures reproductibles) :
 * N philosophes, réflexion 100 à 400 ms, repas 100 à 300 ms, 20 s de mesure.
 *  - Jetons : le vrai TokenProtocol ; réseau en mémoire avec 1 ms de latence par message (localhost).
 *  - ZooKeeper : la vraie boucle (SupervisorPhilosopherLoop) et ZooKeeperForkClient, un vrai serveur
 *    ZooKeeper dans la JVM (TestingServer), une session par philosophe.
 * Lancer :  mvn -pl philosopher-service test -Dtest=ComparaisonJetonsZooKeeperPerfTest -Dperf=true
 */
@EnabledIfSystemProperty(named = "perf", matches = "true")
class ComparaisonJetonsZooKeeperPerfTest {

    private static final long RUN_MS = 20_000;

    /** Repas, attentes (HUNGRY -> EATING) et violations, communs aux deux solutions. */
    private static final class Stats implements ProtocolEvents {
        final int[] user;
        final long[] hungrySince;
        final AtomicInteger meals = new AtomicInteger();
        final AtomicInteger violations = new AtomicInteger();
        final AtomicLong totalWait = new AtomicLong();
        final AtomicLong maxWait = new AtomicLong();
        final AtomicInteger eats = new AtomicInteger();
        final int id;

        Stats(int id, int[] user, long[] hungrySince) {
            this.id = id;
            this.user = user;
            this.hungrySince = hungrySince;
        }

        @Override
        public void emit(String event, long clock, List<Integer> forks) {
            long now = System.currentTimeMillis();
            synchronized (user) {
                switch (event) {
                    case "HUNGRY" -> {
                        if (hungrySince[id] == 0) hungrySince[id] = now;
                    }
                    case "EATING" -> {
                        for (int f : forks) {
                            if (user[f] != 0) violations.incrementAndGet();
                            user[f] = id;
                        }
                        long w = now - hungrySince[id];
                        hungrySince[id] = 0;
                        totalWait.addAndGet(w);
                        maxWait.accumulateAndGet(w, Math::max);
                        eats.incrementAndGet();
                    }
                    default -> {
                        for (int f = 0; f < user.length; f++) if (user[f] == id) user[f] = 0;
                        meals.incrementAndGet();
                    }
                }
            }
        }
    }

    private static String line(String name, int n, List<Stats> all, long messages) {
        int meals = all.stream().mapToInt(s -> s.meals.get()).sum();
        int eats = all.stream().mapToInt(s -> s.eats.get()).sum();
        long total = all.stream().mapToLong(s -> s.totalWait.get()).sum();
        long max = all.stream().mapToLong(s -> s.maxWait.get()).max().orElse(0);
        int min = all.stream().mapToInt(s -> s.meals.get()).min().orElse(0);
        int maxMeals = all.stream().mapToInt(s -> s.meals.get()).max().orElse(0);
        int violations = all.stream().mapToInt(s -> s.violations.get()).sum();
        return String.format("| %s | %d | %d | %d ms | %d ms | %d à %d | %s | %d |", name, n,
                meals * 60_000L / RUN_MS, eats == 0 ? 0 : total / eats, max, min, maxMeals,
                messages < 0 ? "—" : String.format("%.1f", (double) messages / Math.max(1, meals)), violations);
    }

    private static String tokens(int n) throws Exception {
        int[] user = new int[n];
        long[] hungry = new long[n + 1];
        TokenProtocol[] philo = new TokenProtocol[n + 1];
        ScheduledExecutorService net = Executors.newScheduledThreadPool(8);
        AtomicLong messages = new AtomicLong();
        ProtocolPeers peers = new ProtocolPeers() {
            void later(Runnable r) {
                messages.incrementAndGet();
                net.schedule(r, 1, TimeUnit.MILLISECONDS);
            }

            public void sendRequest(int to, RequestMessage m) { later(() -> philo[to].onRequest(m)); }

            public void sendToken(int to, TokenMessage m) { later(() -> philo[to].onToken(m)); }

            public void sendRelease(int to, ReleaseMessage m) { later(() -> philo[to].onRelease(m)); }
        };
        List<Stats> stats = new ArrayList<>();
        for (int p = 1; p <= n; p++) {
            Stats s = new Stats(p, user, hungry);
            stats.add(s);
            philo[p] = new TokenProtocol(p, n, peers, s);
        }
        ScheduledExecutorService retransmit = Executors.newSingleThreadScheduledExecutor();
        retransmit.scheduleWithFixedDelay(() -> {
            for (int p = 1; p <= n; p++) philo[p].retransmitRequest();
        }, 2, 2, TimeUnit.SECONDS);
        ExecutorService loops = Executors.newFixedThreadPool(n);
        long end = System.currentTimeMillis() + RUN_MS;
        List<java.util.concurrent.Future<?>> fs = new ArrayList<>();
        for (int p = 1; p <= n; p++) {
            TokenProtocol me = philo[p];
            fs.add(loops.submit(() -> {
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                while (System.currentTimeMillis() < end) {
                    Thread.sleep(100 + rnd.nextInt(301));
                    me.becomeHungry();
                    while (!me.awaitEating(100)) { }
                    Thread.sleep(100 + rnd.nextInt(201));
                    me.finishMeal();
                }
                return null;
            }));
        }
        for (var f : fs) f.get(60, TimeUnit.SECONDS);
        retransmit.shutdownNow();
        net.shutdown();
        loops.shutdown();
        return line("Jetons", n, stats, messages.get());
    }

    private static String zookeeper(int n) throws Exception {
        int[] user = new int[n];
        long[] hungry = new long[n + 1];
        List<Stats> stats = new ArrayList<>();
        List<CuratorFramework> sessions = new ArrayList<>();
        List<SupervisorPhilosopherLoop> loops = new ArrayList<>();
        try (TestingServer server = new TestingServer(true)) {
            for (int p = 1; p <= n; p++) {
                CuratorFramework c = CuratorFrameworkFactory.newClient(server.getConnectString(), 20_000, 5_000, new RetryOneTime(200));
                c.start();
                c.blockUntilConnected(10, TimeUnit.SECONDS);
                sessions.add(c);
                Stats s = new Stats(p, user, hungry);
                stats.add(s);
                var loop = new SupervisorPhilosopherLoop(p, n, true, s, new ZooKeeperForkClient(p, c, 300),
                        100, 400, 100, 300, 0);
                loop.start();
                loops.add(loop);
            }
            loops.forEach(SupervisorPhilosopherLoop::startCommand);
            Thread.sleep(RUN_MS);
            loops.forEach(SupervisorPhilosopherLoop::stopCommand);
            Thread.sleep(1000);
            loops.forEach(SupervisorPhilosopherLoop::shutdown);
            Thread.sleep(300);
            sessions.forEach(CuratorFramework::close);
        }
        return line("ZooKeeper", n, stats, -1);
    }

    @Test
    void comparer() throws Exception {
        List<String> rows = new ArrayList<>();
        for (int n : new int[]{5, 10}) {
            rows.add(tokens(n));
            rows.add(zookeeper(n));
        }
        System.out.println("\n| Solution | N | Repas / min | Attente moyenne | Attente max | Repas par philosophe | Messages HTTP / repas | Violations |");
        System.out.println("|---|---|---|---|---|---|---|---|");
        rows.forEach(System.out::println);
        for (String r : rows) assertEquals("0 |", r.substring(r.length() - 3), "violation dans : " + r);
    }
}
