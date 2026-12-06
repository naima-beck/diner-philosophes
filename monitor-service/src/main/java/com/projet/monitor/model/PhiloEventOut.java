package com.projet.monitor.model;

import java.util.List;

/**
 * Événement envoyé au dashboard, au format "philo-event" (CONTRACT.md, section 3), avec l'état global des
 * fourchettes et le total des violations depuis le dernier RESET (pour que le compteur du dashboard reste à jour).
 */
public record PhiloEventOut(int philoId, String event, int clock, String timestamp, List<ForkView> forks, int violations) {
}
