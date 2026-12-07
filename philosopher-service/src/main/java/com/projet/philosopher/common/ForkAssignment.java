package com.projet.philosopher.common;

import java.util.List;

public final class ForkAssignment {

    private ForkAssignment() {
        // classe utilitaire : pas d'instance
    }

    /**
     * Fourchettes utilisées par le philosophe philoId (1..philoCount),
     * dans l'ordre [droite, gauche].
     */
    public static List<Integer> forksOf(int philoId, int philoCount) {
        if (philoCount < 2) {
            throw new IllegalArgumentException("Il faut au moins 2 philosophes : " + philoCount);
        }
        if (philoId < 1 || philoId > philoCount) {
            throw new IllegalArgumentException(
                    "philoId doit être entre 1 et " + philoCount + " : " + philoId);
        }

        int droite = (philoId - 2 + philoCount) % philoCount;
        int gauche = philoId - 1;
        return List.of(droite, gauche);
    }
}