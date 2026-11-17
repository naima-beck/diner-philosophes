package com.projet.philosopher.protocol;

import java.util.List;

/**
 * Publication des événements HUNGRY / EATING / DONE (CONTRACT.md 2.1).
 * Doit être non bloquante ET garder l'ordre des appels (un philosophe = ordre strict).
 */
public interface ProtocolEvents {
    void emit(String event, long clock, List<Integer> heldForks);
}
