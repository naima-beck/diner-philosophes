package com.projet.monitor.model;

import java.util.List;

/**
 * Résultat du traitement d'un message : soit accepté (event rempli, avec d'éventuelles violations
 * à signaler), soit rejeté (rejection explique pourquoi).
 */
public record ApplyResult(PhiloEventOut event, List<String> violations, String rejection) {

    public static ApplyResult accepted(PhiloEventOut event, List<String> violations) {
        return new ApplyResult(event, List.copyOf(violations), null);
    }

    public static ApplyResult rejected(String reason) {
        return new ApplyResult(null, List.of(), reason);
    }

    public boolean isRejected() {
        return rejection != null;
    }
}
