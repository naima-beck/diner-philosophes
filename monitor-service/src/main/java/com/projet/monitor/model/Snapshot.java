package com.projet.monitor.model;

import java.util.List;

/** Photo complète de l'état, au format de l'événement SSE "snapshot" (CONTRACT.md, section 3). */
public record Snapshot(List<PhilosopherView> philosophers, List<ForkView> forks, List<HistoryEntry> history, Stats stats) {
}
