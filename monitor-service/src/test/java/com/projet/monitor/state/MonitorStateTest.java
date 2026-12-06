package com.projet.monitor.state;

import com.projet.monitor.model.ApplyResult;
import com.projet.monitor.model.ForkView;
import com.projet.monitor.model.PhiloEventMessage;
import com.projet.monitor.model.PhilosopherView;
import com.projet.monitor.model.Snapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MonitorStateTest {

    private MonitorState state;

    @BeforeEach
    void setUp() {
        state = new MonitorState(Roster.defaultFive(), 200);
    }

    private static PhiloEventMessage event(int philoId, String event, int clock, String timestamp, Integer... forks) {
        return new PhiloEventMessage(philoId, event, clock, timestamp, List.of(forks));
    }

    private static PhilosopherView philosopher(Snapshot snapshot, int id) {
        return snapshot.philosophers().stream().filter(p -> p.id() == id).findFirst().orElseThrow();
    }

    private static ForkView fork(Snapshot snapshot, int id) {
        return snapshot.forks().get(id);
    }

    @Test
    void etatInitial_toutLeMondePenseEtLesFourchettesSontLibres() {
        Snapshot snapshot = state.snapshot();

        assertEquals(5, snapshot.philosophers().size());
        assertTrue(snapshot.philosophers().stream().allMatch(p -> p.state().equals("PENSER") && p.clock() == 0));
        assertTrue(snapshot.forks().stream().allMatch(f -> f.holder() == null));
        assertEquals(0, snapshot.history().size());
    }

    @Test
    void eating_donneLesDeuxFourchettesAuPhilosopheEtLeMetEnMangeant() {
        ApplyResult result = state.apply(event(2, "EATING", 46, "2026-11-07T16:40:00.123Z", 1, 2));

        assertFalse(result.isRejected());
        assertTrue(result.violations().isEmpty());
        Snapshot snapshot = state.snapshot();
        assertEquals("MANGER", philosopher(snapshot, 2).state());
        assertEquals(46, philosopher(snapshot, 2).clock());
        assertEquals(2, fork(snapshot, 1).holder());
        assertEquals(2, fork(snapshot, 2).holder());
        assertNull(fork(snapshot, 0).holder());
        // l'événement renvoyé au dashboard contient l'état global des fourchettes
        assertEquals(2, result.event().forks().get(1).holder());
    }

    @Test
    void done_libereLesFourchettesEtCompteLeRepas() {
        state.apply(event(2, "EATING", 46, "2026-11-07T16:40:00Z", 1, 2));
        state.apply(event(2, "DONE", 47, "2026-11-07T16:40:03Z"));

        Snapshot snapshot = state.snapshot();
        assertEquals("PENSER", philosopher(snapshot, 2).state());
        assertNull(fork(snapshot, 1).holder());
        assertNull(fork(snapshot, 2).holder());
        assertEquals(1, snapshot.stats().totalMeals());
    }

    @Test
    void attenteMax_estLaDureeEntreHungryEtEating() {
        state.apply(event(3, "HUNGRY", 1, "2026-11-07T16:40:00.000Z"));
        state.apply(event(3, "EATING", 2, "2026-11-07T16:40:05.500Z", 2, 3));

        assertEquals(5.5, state.snapshot().stats().maxWait(), 0.0001);
    }

    @Test
    void uneFourchetteDeclareeParDeuxPhilosophes_estUneViolation() {
        state.apply(event(1, "EATING", 1, "2026-11-07T16:40:00Z", 4, 0));
        ApplyResult result = state.apply(event(2, "EATING", 1, "2026-11-07T16:40:01Z", 0, 1));

        assertFalse(result.isRejected());
        assertEquals(1, result.violations().size());
        assertEquals(1, state.snapshot().stats().violations());
        // Le total part aussi avec l'événement : le compteur du dashboard se met à jour sans attendre un snapshot
        assertEquals(1, result.event().violations());
    }

    @Test
    void leModeEstEnvoyeDansLeSnapshot_etLeModeFreeNePartagePasLesFourchettes() {
        MonitorState free = new MonitorState(Roster.defaultFive(), 200, "free");
        ApplyResult result = free.apply(event(1, "EATING", 1, "2026-11-07T16:40:00Z"));

        assertEquals("free", free.snapshot().mode());
        assertTrue(result.violations().isEmpty(), "manger sans fourchette est normal en mode free");
        assertEquals("zookeeper", new MonitorState(Roster.defaultFive(), 200, "zookeeper").snapshot().mode());
    }

    @Test
    void manger_avecMoinsDeDeuxFourchettes_estUneViolation() {
        ApplyResult result = state.apply(event(1, "EATING", 1, "2026-11-07T16:40:00Z", 0));

        assertEquals(1, result.violations().size());
    }

    @Test
    void modeFree_mangerSansFourchette_nEstPasUneViolation() {
        MonitorState free = new MonitorState(Roster.defaultFive(), 200, false);
        free.apply(event(1, "HUNGRY", 1, "2026-10-25T18:42:00.000Z"));
        free.apply(event(2, "HUNGRY", 1, "2026-10-25T18:42:00.000Z"));
        var r1 = free.apply(event(1, "EATING", 2, "2026-10-25T18:42:01.000Z"));
        var r2 = free.apply(event(2, "EATING", 2, "2026-10-25T18:42:01.000Z"));

        assertTrue(r1.violations().isEmpty());
        assertTrue(r2.violations().isEmpty());
        assertEquals(0, free.snapshot().stats().violations());
        assertEquals("MANGER", philosopher(free.snapshot(), 1).state());
        assertEquals("MANGER", philosopher(free.snapshot(), 2).state());
    }

    @Test
    void attenteMax_unSecondHungryAvecFourchetteNeRemetPasLAttenteAZero() {
        state.apply(event(1, "HUNGRY", 1, "2026-11-07T16:40:00Z"));
        state.apply(event(1, "HUNGRY", 2, "2026-11-07T16:40:03Z", 4));
        state.apply(event(1, "EATING", 3, "2026-11-07T16:40:05Z", 4, 0));

        assertEquals(5.0, state.snapshot().stats().maxWait(), 0.001);
    }

    @Test
    void attenteMax_unNouveauHungrySansFourchetteRedemarreLAttente() {
        state.apply(event(1, "HUNGRY", 1, "2026-11-07T16:30:00Z"));   // vieux HUNGRY (avant un RESET par exemple)
        state.apply(event(1, "HUNGRY", 1, "2026-11-07T16:40:00Z"));
        state.apply(event(1, "EATING", 2, "2026-11-07T16:40:02Z", 4, 0));

        assertEquals(2.0, state.snapshot().stats().maxWait(), 0.001);
    }

    @Test
    void messagesInvalides_sontRejetesSansToucherAEtat() {
        assertTrue(state.apply(event(99, "EATING", 1, "2026-11-07T16:40:00Z", 0, 1)).isRejected());
        assertTrue(state.apply(event(1, "DANCING", 1, "2026-11-07T16:40:00Z")).isRejected());
        assertTrue(state.apply(event(1, "EATING", 1, "pas une date", 0, 1)).isRejected());
        assertTrue(state.apply(event(1, "EATING", 1, "2026-11-07T16:40:00Z", 0, 7)).isRejected());
        assertTrue(state.apply(new PhiloEventMessage(1, "EATING", 1, "2026-11-07T16:40:00Z", null)).isRejected());
        assertTrue(state.apply(new PhiloEventMessage(1, "EATING", null, "2026-11-07T16:40:00Z", List.of(0, 1))).isRejected());
        assertTrue(state.apply(null).isRejected());

        assertEquals(0, state.snapshot().history().size());
        assertEquals("PENSER", philosopher(state.snapshot(), 1).state());
    }

    @Test
    void historique_estNumerotedansLOrdreDArriveeEtBorne() {
        MonitorState small = new MonitorState(Roster.defaultFive(), 3);
        for (int i = 1; i <= 5; i++) {
            small.apply(event(1, i % 2 == 1 ? "HUNGRY" : "DONE", i, "2026-11-07T16:40:00Z"));
        }

        var history = small.snapshot().history();
        assertEquals(3, history.size());
        assertEquals(3L, history.get(0).seq());
        assertEquals(5L, history.get(2).seq());
    }

    @Test
    void reset_remetToutAZero() {
        state.apply(event(2, "EATING", 46, "2026-11-07T16:40:00Z", 1, 2));
        state.reset();

        Snapshot snapshot = state.snapshot();
        assertEquals("PENSER", philosopher(snapshot, 2).state());
        assertEquals(0, philosopher(snapshot, 2).clock());
        assertNull(fork(snapshot, 1).holder());
        assertEquals(0, snapshot.history().size());
        assertEquals(0, snapshot.stats().totalMeals());
    }
}
