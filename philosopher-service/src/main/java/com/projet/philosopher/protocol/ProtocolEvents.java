package com.projet.philosopher.protocol;

import java.util.List;

/**
 * Publication des événements HUNGRY / EATING / DONE (CONTRACT.md 2.1).
 * Doit être non bloquante ET garder l'ordre des appels (un philosophe = ordre strict).
 */
public interface ProtocolEvents {
    void emit(String event, long clock, List<Integer> heldForks);

    /**
     * Bloque jusqu'à ce que les événements déjà émis soient reçus par Kafka (ou au plus 10 s).
     * Utilisé avant de rendre des fourchettes : le DONE doit être dans Kafka avant qu'un voisin
     * puisse annoncer qu'il tient la même fourchette. Par défaut : rien à attendre.
     */
    default void awaitDelivered() {
    }
}
