package com.projet.monitor.model;

/** Une ligne du journal d'événements. seq = ordre d'arrivée au moniteur (pas l'horloge du philosophe). */
public record HistoryEntry(long seq, int philoId, String name, String event, int clock, String avatar) {
}
