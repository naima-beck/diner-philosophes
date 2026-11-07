package com.projet.monitor.dev;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * OUTIL DE DEV : une table de philosophes simulée, en Java pur (testable sans Spring ni Kafka).
 * Elle respecte l'exclusion mutuelle : un philosophe ne prend les deux fourchettes que si elles sont libres.
 * Philosophe id (1..N) utilise les fourchettes (id-1) et (id mod N) : CONTRACT.md, section 1.
 */
public final class FakeTable {

    private enum Mode { THINKING, HUNGRY, EATING }

    private final int n;
    private final Random random;
    private final Mode[] modes;
    private final int[] countdown;
    private final int[] clocks;
    private final Integer[] forkHolder;

    public FakeTable(int n, Random random) {
        this.n = n;
        this.random = random;
        this.modes = new Mode[n];
        this.countdown = new int[n];
        this.clocks = new int[n];
        this.forkHolder = new Integer[n];
        reset();
    }

    public void reset() {
        for (int i = 0; i < n; i++) {
            modes[i] = Mode.THINKING;
            countdown[i] = 1 + random.nextInt(4);
            clocks[i] = 0;
            forkHolder[i] = null;
        }
    }

    /** Fait avancer la simulation d'un pas et renvoie les messages JSON à publier (au format CONTRACT.md 2.1). */
    public List<String> step() {
        List<String> out = new ArrayList<>();
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < n; i++) order.add(i);
        Collections.shuffle(order, random);

        for (int i : order) {
            int id = i + 1;
            int left = i;
            int right = (i + 1) % n;
            switch (modes[i]) {
                case THINKING -> {
                    if (--countdown[i] <= 0) {
                        modes[i] = Mode.HUNGRY;
                        out.add(json(id, "HUNGRY", ++clocks[i], List.of()));
                    }
                }
                case HUNGRY -> {
                    if (forkHolder[left] == null && forkHolder[right] == null) {
                        forkHolder[left] = id;
                        forkHolder[right] = id;
                        modes[i] = Mode.EATING;
                        countdown[i] = 3 + random.nextInt(3);
                        out.add(json(id, "EATING", ++clocks[i], List.of(left, right)));
                    }
                }
                case EATING -> {
                    if (--countdown[i] <= 0) {
                        forkHolder[left] = null;
                        forkHolder[right] = null;
                        modes[i] = Mode.THINKING;
                        countdown[i] = 2 + random.nextInt(5);
                        out.add(json(id, "DONE", ++clocks[i], List.of()));
                    }
                }
            }
        }
        return out;
    }

    private static String json(int id, String event, int clock, List<Integer> forks) {
        return "{\"philoId\":" + id + ",\"event\":\"" + event + "\",\"clock\":" + clock
                + ",\"timestamp\":\"" + Instant.now() + "\",\"heldForks\":" + forks + "}";
    }
}
