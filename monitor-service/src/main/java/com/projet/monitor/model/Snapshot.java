package com.projet.monitor.model;

import java.util.List;

/**
 * Photo complète de l'état, au format de l'événement SSE "snapshot" (CONTRACT.md, section 3).
 * {@code mode} : PHILOSOPHER_MODE en cours (affiché par le dashboard), null s'il n'est pas connu.
 */
public record Snapshot(List<PhilosopherView> philosophers, List<ForkView> forks, List<HistoryEntry> history, Stats stats, String mode) {
}
