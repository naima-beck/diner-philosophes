package com.projet.philosopher.token;

import com.projet.philosopher.events.ProtocolEvents;
import com.projet.philosopher.token.message.ReleaseMessage;
import com.projet.philosopher.token.message.RequestMessage;
import com.projet.philosopher.token.message.TokenMessage;
import com.projet.philosopher.token.network.ProtocolPeers;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * §4.3 du sujet : demandes simultanées, vrais threads.
 *
 * TokenProtocolSimulationTest explore des entrelacements sur un seul thread (reproductibles avec une graine).
 * Ici, au contraire, tout est réellement concurrent, comme dans le service : chaque philosophe a son thread,
 * et chaque message est livré par un pool de 8 threads, avec un retard aléatoire (donc dans le désordre),
 * parfois en double, et des demandes parfois perdues (rattrapées par la retransmission). Plusieurs messages
 * arrivent donc en même temps sur un même philosophe, comme plusieurs requêtes HTTP sur Tomcat.
 *
 * Vérification exacte (même JVM, même mémoire) : au moment où un philosophe publie EATING, aucune de ses
 * deux fourchettes ne doit être utilisée par un autre philosophe qui n'a pas encore publié DONE.
 */
class TokenProtocolConcurrencyTest {

    /** Réseau asynchrone : chaque envoi est livré plus tard, sur un autre thread. */
    private static final class AsyncNetwork implements ProtocolPeers {
        final TokenProtocol[] philo;
        final ScheduledExecutorService delivery = Executors.newScheduledThreadPool(8);
        final AtomicReference<Throwable> crash = new AtomicReference<>();

        AsyncNetwork(int n) {
            philo = new TokenProtocol[n + 1];
        }

        private void deliver(Runnable r, boolean mayDrop) {
            ThreadLocalRandom rnd = ThreadLocalRandom.current();
            if (mayDrop && rnd.nextInt(10) == 0) return;                 // demande perdue
            int copies = rnd.nextInt(10) == 0 ? 2 : 1;                   // parfois livrée deux fois
            for (int c = 0; c < copies; c++) {
                delivery.schedule(() -> {
                    try {
                        r.run();
                    } catch (Throwable t) {
                        crash.compareAndSet(null, t);
                    }
                }, rnd.nextInt(3000), TimeUnit.MICROSECONDS);
            }
        }

        @Override
        public void sendRequest(int to, RequestMessage m) {
            deliver(() -> philo[to].onRequest(m), true);
        }

        @Override
        public void sendToken(int to, TokenMessage m) {
            deliver(() -> philo[to].onToken(m), false);
        }

        @Override
        public void sendRelease(int to, ReleaseMessage m) {
            deliver(() -> philo[to].onRelease(m), false);
        }
    }

    @ParameterizedTest(name = "N = {0}")
    @ValueSource(ints = {2, 3, 5, 7, 10})
    void demandesSimultanees_jamaisDeuxPhilosophesSurLaMemeFourchette(int n) throws Exception {
        AsyncNetwork net = new AsyncNetwork(n);
        int[] user = new int[n];                      // fourchette -> philosophe qui mange avec (0 = libre)
        AtomicInteger violations = new AtomicInteger();
        AtomicInteger[] meals = new AtomicInteger[n + 1];

        for (int p = 1; p <= n; p++) {
            int id = p;
            meals[p] = new AtomicInteger();
            ProtocolEvents events = (event, clock, forks) -> {
                synchronized (user) {
                    if (event.equals("EATING")) {
                        for (int f : forks) {
                            if (user[f] != 0) violations.incrementAndGet();
                            user[f] = id;
                        }
                    } else if (event.equals("DONE")) {
                        for (int f = 0; f < n; f++) if (user[f] == id) user[f] = 0;
                        meals[id].incrementAndGet();
                    }
                }
            };
            net.philo[p] = new TokenProtocol(p, n, net, events);
        }

        // Retransmission des demandes (toutes les 2 s dans le service, ici toutes les 5 ms)
        ScheduledExecutorService retransmit = Executors.newSingleThreadScheduledExecutor();
        retransmit.scheduleWithFixedDelay(() -> {
            for (int p = 1; p <= n; p++) net.philo[p].retransmitRequest();
        }, 5, 5, TimeUnit.MILLISECONDS);

        long end = System.currentTimeMillis() + 3000;
        ExecutorService philosophers = Executors.newFixedThreadPool(n);
        List<Future<?>> loops = new ArrayList<>();
        for (int p = 1; p <= n; p++) {
            TokenProtocol me = net.philo[p];
            loops.add(philosophers.submit(() -> {
                ThreadLocalRandom rnd = ThreadLocalRandom.current();
                while (System.currentTimeMillis() < end) {
                    me.becomeHungry();                                   // tout le monde a faim presque en même temps
                    while (!me.awaitEating(50)) {
                        if (System.currentTimeMillis() > end + 5000) throw new AssertionError("famine ou interblocage");
                    }
                    Thread.sleep(rnd.nextInt(2));                        // mange
                    me.finishMeal();
                    Thread.sleep(rnd.nextInt(2));                        // pense
                }
                return null;
            }));
        }
        for (Future<?> f : loops) f.get(20, TimeUnit.SECONDS);
        retransmit.shutdownNow();
        // Laisser arriver les derniers messages en route (un jeton en transit n'est pas perdu)
        var pool = (java.util.concurrent.ScheduledThreadPoolExecutor) net.delivery;
        long quietDeadline = System.currentTimeMillis() + 5000;
        while ((!pool.getQueue().isEmpty() || pool.getActiveCount() > 0) && System.currentTimeMillis() < quietDeadline) {
            Thread.sleep(10);
        }
        net.delivery.shutdown();
        net.delivery.awaitTermination(5, TimeUnit.SECONDS);
        philosophers.shutdown();

        assertNull(net.crash.get(), "un message a fait planter un philosophe");
        assertEquals(0, violations.get(), "deux philosophes ont mangé avec la même fourchette");

        int min = Integer.MAX_VALUE, max = 0;
        for (int p = 1; p <= n; p++) {
            min = Math.min(min, meals[p].get());
            max = Math.max(max, meals[p].get());
        }
        assertTrue(min >= 10, "chaque philosophe doit manger régulièrement, min=" + min);
        // Équité : personne n'est servi beaucoup moins que les autres (demande la plus ancienne d'abord)
        assertTrue(min * 3 >= max, "écart d'équité trop grand : min=" + min + " max=" + max);

        // Au repos (plus personne n'a faim, plus aucun message en route) : chaque jeton existe exactement une fois
        int[] owners = new int[n];
        for (int p = 1; p <= n; p++) {
            for (int f : net.philo[p].view().tokens()) owners[f]++;
        }
        for (int f = 0; f < n; f++) {
            assertEquals(1, owners[f], "jeton de la fourchette " + f + " : ni perdu ni dupliqué");
        }
    }
}
