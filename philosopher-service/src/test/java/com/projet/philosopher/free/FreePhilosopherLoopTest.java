package com.projet.philosopher.free;

import com.projet.philosopher.events.ProtocolEvents;

import com.projet.philosopher.events.ProtocolEvents;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FreePhilosopherLoopTest {

    private static List<String> record(List<String> log, int philoId, String event, long clock, List<Integer> forks) {
        log.add(philoId + " " + event + " " + clock + " " + forks);
        return log;
    }

    @Test
    void cycleHungryEatingDone_sansFourchette_etTousMangentEnMemeTemps() throws Exception {
        List<String> log = Collections.synchronizedList(new ArrayList<>());
        List<FreePhilosopherLoop> loops = new ArrayList<>();
        for (int p = 1; p <= 5; p++) {
            int id = p;
            ProtocolEvents events = (e, c, f) -> record(log, id, e, c, f);
            loops.add(new FreePhilosopherLoop(p, events, 10, 20, 300, 300));
        }
        loops.forEach(FreePhilosopherLoop::init);
        loops.forEach(FreePhilosopherLoop::startCommand);
        Thread.sleep(200);   // tous ont pensé 10 à 20 ms puis mangent 300 ms

        List<String> snapshot;
        synchronized (log) {
            snapshot = List.copyOf(log);
        }
        long eatingNow = snapshot.stream().filter(s -> s.contains(" EATING ")).count();
        assertEquals(5, eatingNow, "les 5 mangent en même temps : " + snapshot);
        assertTrue(snapshot.contains("1 HUNGRY 1 []"));
        assertTrue(snapshot.contains("1 EATING 2 []"));
        loops.forEach(FreePhilosopherLoop::shutdown);
    }

    @Test
    void resetPendantUnRepas_pasDeDone_etHorlogeRemiseAZero() throws Exception {
        List<String> log = Collections.synchronizedList(new ArrayList<>());
        FreePhilosopherLoop loop = new FreePhilosopherLoop(1, (e, c, f) -> record(log, 1, e, c, f), 10, 10, 500, 500);
        loop.init();
        loop.startCommand();
        Thread.sleep(150);                       // en train de manger
        loop.resetCommand(42);
        Thread.sleep(600);                       // le repas aurait fini ici sans RESET
        assertEquals(List.of("1 HUNGRY 1 []", "1 EATING 2 []"), List.copyOf(log));

        loop.resetCommand(42);                   // même gen : ignoré
        loop.startCommand();
        Thread.sleep(100);
        assertTrue(log.contains("1 HUNGRY 1 []") && log.lastIndexOf("1 HUNGRY 1 []") == 2,
                "l'horloge repart de 1 après RESET : " + log);
        loop.shutdown();
    }
}
