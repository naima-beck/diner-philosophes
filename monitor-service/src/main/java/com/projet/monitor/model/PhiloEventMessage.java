package com.projet.monitor.model;

import java.util.List;

/**
 * Message reçu sur le topic Kafka "philosopher-events" (CONTRACT.md, section 2.1).
 * Les champs sont des objets (Integer) pour pouvoir détecter un champ manquant (null).
 *
 * @param heldForks les fourchettes détenues par ce philosophe juste après l'événement
 */
public record PhiloEventMessage(Integer philoId, String event, Integer clock, String timestamp, List<Integer> heldForks) {
}
