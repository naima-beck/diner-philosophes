package com.projet.philosopher.zookeeper;

import com.projet.philosopher.events.ProtocolEvents;
import com.projet.philosopher.supervisor.SupervisorPhilosopherLoop;

import com.projet.philosopher.events.ProtocolEvents;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.retry.RetryOneTime;
import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mode zookeeper (§3.4), contre un vrai serveur ZooKeeper lancé dans la JVM de test. */
class ZooKeeperForkClientTest {

    private TestingServer server;
    private final List<CuratorFramework> clients = new ArrayList<>();
    private final List<SupervisorPhilosopherLoop> loops = new ArrayList<>();

    @BeforeEach
    void startServer() throws Exception {
        server = new TestingServer(true);
    }

    @AfterEach
    void stop() throws Exception {
        loops.forEach(SupervisorPhilosopherLoop::shutdown);
        Thread.sleep(300);
        clients.forEach(CuratorFramework::close);
        server.close();
    }

    /** Un client Curator = un philosophe (une session ZooKeeper à lui). */
    private CuratorFramework newSession(int sessionTimeoutMs) throws InterruptedException {
        CuratorFramework c = CuratorFrameworkFactory.newClient(server.getConnectString(), sessionTimeoutMs, 3000, new RetryOneTime(200));
        c.start();
        assertTrue(c.blockUntilConnected(10, TimeUnit.SECONDS));
        clients.add(c);
        return c;
    }

    /** Exécute dans un thread dédié : InterProcessMutex appartient au thread qui l'a pris. */
    private static <T> T inThread(ExecutorService thread, java.util.concurrent.Callable<T> call) throws Exception {
        return thread.submit(call).get(10, TimeUnit.SECONDS);
    }

    @Test
    void uneFourchetteNeSeDonneQuAUnSeulPhilosophe() throws Exception {
        ExecutorService t1 = Executors.newSingleThreadExecutor();
        ExecutorService t2 = Executors.newSingleThreadExecutor();
        var p1 = new ZooKeeperForkClient(1, newSession(10_000), 200);
        var p2 = new ZooKeeperForkClient(2, newSession(10_000), 200);

        assertTrue(inThread(t1, () -> p1.acquire(0)));
        assertFalse(inThread(t2, () -> p2.acquire(0)), "la fourchette 0 est déjà prise");
        assertFalse(inThread(t2, () -> p2.acquireBoth(List.of(0, 1))), "tout ou rien : 0 est prise");

        inThread(t1, () -> { p1.release(0); return null; });
        assertTrue(inThread(t2, () -> p2.acquireBoth(List.of(1, 0))));
        t1.shutdown();
        t2.shutdown();
    }

    /**
     * Différence clé avec les jetons : un philosophe tombe en tenant une fourchette. Sa session expire,
     * ZooKeeper supprime son nœud éphémère, et la fourchette redevient disponible pour les autres.
     */
    @Test
    void philosopheTombeEnTenantUneFourchette_saSessionExpireEtLaFourchetteSeLibere() throws Exception {
        ExecutorService t1 = Executors.newSingleThreadExecutor();
        ExecutorService t2 = Executors.newSingleThreadExecutor();
        CuratorFramework crashed = newSession(2_000);
        var p1 = new ZooKeeperForkClient(1, crashed, 200);
        var p2 = new ZooKeeperForkClient(2, newSession(10_000), 200);

        assertTrue(inThread(t1, () -> p1.acquire(3)));
        assertFalse(inThread(t2, () -> p2.acquire(3)));

        // Panne : le serveur fait expirer la session de p1 (comme s'il ne donnait plus signe de vie)
        crashed.getZookeeperClient().getZooKeeper().getTestable().injectSessionExpiration();

        boolean obtained = false;
        long deadline = System.currentTimeMillis() + 10_000;
        while (!obtained && System.currentTimeMillis() < deadline) {
            obtained = inThread(t2, () -> p2.acquire(3));
        }
        assertTrue(obtained, "la fourchette du philosophe tombé doit revenir aux autres");
        t1.shutdown();
        t2.shutdown();
    }

    /** 5 philosophes, 5 sessions, les vraies boucles : tout le monde mange, jamais deux voisins à la fois. */
    @Test
    void cinqPhilosophes_toutLeMondeMangeSansViolation() throws Exception {
        int n = 5;
        Map<Integer, List<Integer>> declared = new HashMap<>();
        AtomicInteger violations = new AtomicInteger();
        AtomicInteger[] meals = new AtomicInteger[n + 1];
        for (int p = 1; p <= n; p++) meals[p] = new AtomicInteger();

        for (int p = 1; p <= n; p++) {
            int id = p;
            ProtocolEvents events = (event, clock, held) -> {
                synchronized (declared) {
                    for (var other : declared.entrySet()) {
                        if (other.getKey() != id) {
                            for (int f : held) if (other.getValue().contains(f)) violations.incrementAndGet();
                        }
                    }
                    if (event.equals("EATING") && held.size() != 2) violations.incrementAndGet();
                    declared.put(id, held);
                    if (event.equals("DONE")) meals[id].incrementAndGet();
                }
            };
            var loop = new SupervisorPhilosopherLoop(p, n, true, events,
                    new ZooKeeperForkClient(p, newSession(10_000), 200), 5, 20, 5, 20, 0);
            loop.start();
            loops.add(loop);
        }
        loops.forEach(SupervisorPhilosopherLoop::startCommand);
        Thread.sleep(4000);
        loops.forEach(SupervisorPhilosopherLoop::stopCommand);
        Thread.sleep(500);

        assertEquals(0, violations.get());
        for (int p = 1; p <= n; p++) {
            assertTrue(meals[p].get() >= 3, "le philosophe " + p + " a mangé " + meals[p].get() + " fois");
        }
    }
}
