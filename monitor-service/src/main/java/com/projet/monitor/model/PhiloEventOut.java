package com.projet.monitor.model;

import java.util.List;

/** Événement envoyé au dashboard, au format "philo-event" (CONTRACT.md, section 3), avec l'état global des fourchettes. */
public record PhiloEventOut(int philoId, String event, int clock, String timestamp, List<ForkView> forks) {
}
