package com.projet.supervisor.fork;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ForkControllerTest {

    private ForkController controller;

    @BeforeEach
    void setUp() {
        controller = new ForkController(5);
    }

    private static Map<String, Object> philo(int id) {
        return Map.of("philoId", id);
    }

    private static Map<String, Object> both(int id, int a, int b) {
        return Map.of("philoId", id, "forks", List.of(a, b));
    }

    private Object holderOf(int fork) {
        return controller.getAllForks().get(fork).get("holder");
    }

    @Test
    void acquire_uneFourchetteLibreEstAccordeePuisRefuseeAuVoisin() {
        assertEquals(200, controller.acquire(0, philo(1)).getStatusCode().value());
        var refused = controller.acquire(0, philo(2));
        assertEquals(409, refused.getStatusCode().value());
        assertEquals(1, refused.getBody().get("holder"));
        assertEquals(1, holderOf(0));
    }

    @Test
    void release_seulLeDetenteurPeutRendre() {
        controller.acquire(3, philo(4));
        assertEquals(403, controller.release(3, philo(5)).getStatusCode().value());
        assertEquals(200, controller.release(3, philo(4)).getStatusCode().value());
        assertNull(holderOf(3));
    }

    @Test
    void acquireBoth_toutOuRien() {
        controller.acquire(1, philo(3));
        // le philosophe 2 veut [0, 1] : 1 est prise, donc il n'obtient PAS non plus 0
        assertEquals(409, controller.acquireBoth(both(2, 0, 1)).getStatusCode().value());
        assertNull(holderOf(0));

        controller.release(1, philo(3));
        assertEquals(200, controller.acquireBoth(both(2, 0, 1)).getStatusCode().value());
        assertEquals(2, holderOf(0));
        assertEquals(2, holderOf(1));
    }

    @Test
    void acquireBoth_refuseUnCorpsHorsContrat() {
        assertEquals(400, controller.acquireBoth(Map.of("philoId", 1, "leftFork", 0, "rightFork", 1)).getStatusCode().value());
        assertEquals(400, controller.acquireBoth(both(1, 0, 42)).getStatusCode().value());
        assertEquals(400, controller.acquireBoth(both(1, 2, 2)).getStatusCode().value());
        assertEquals(400, controller.acquire(-1, philo(1)).getStatusCode().value());
    }

    /**
     * 5 philosophes (un thread chacun) demandent leurs deux fourchettes en boucle, en même temps.
     * À chaque repas, on compte les fois où un voisin mange déjà avec une de ces fourchettes.
     */
    private static int violationsSousCharge(ForkController controller) throws Exception {
        int n = 5;
        AtomicInteger[] eating = new AtomicInteger[n];
        for (int i = 0; i < n; i++) eating[i] = new AtomicInteger();
        AtomicInteger violations = new AtomicInteger();
        AtomicInteger meals = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        List<java.util.concurrent.Future<?>> futures = new ArrayList<>();

        for (int p = 1; p <= n; p++) {
            int id = p;
            int right = (p - 2 + n) % n;
            int left = p - 1;
            futures.add(pool.submit(() -> {
                go.await();
                for (int k = 0; k < 50_000; k++) {
                    if (controller.acquireBoth(both(id, right, left)).getStatusCode().value() == 200) {
                        if (eating[right].incrementAndGet() > 1 | eating[left].incrementAndGet() > 1) {
                            violations.incrementAndGet();
                        }
                        meals.incrementAndGet();
                        eating[right].decrementAndGet();
                        eating[left].decrementAndGet();
                        controller.release(right, philo(id));
                        controller.release(left, philo(id));
                    }
                }
                return null;
            }));
        }
        go.countDown();
        for (var f : futures) f.get(30, TimeUnit.SECONDS);
        pool.shutdown();
        assertTrue(meals.get() > 0);
        return violations.get();
    }

    /** §3.2 : avec le verrou, jamais deux voisins avec la même fourchette, et tout est rendu à la fin. */
    @Test
    void acquireBoth_concurrence_jamaisDeuxVoisinsEnMemeTemps() throws Exception {
        assertEquals(0, violationsSousCharge(controller));
        for (int i = 0; i < 5; i++) assertNull(holderOf(i));
    }

    /**
     * §3.1 : le même scénario SANS verrou. Deux threads lisent « libre » pour la même fourchette avant que
     * l'un des deux ne la réserve : elle est accordée deux fois. C'est la faille que le verrou corrige.
     */
    @Test
    void sansVerrou_deuxPhilosophesObtiennentLaMemeFourchette() throws Exception {
        int violations = violationsSousCharge(new ForkController(5, false));
        assertTrue(violations > 0, "sans verrou, on doit observer au moins une fourchette accordée deux fois");
    }
}
