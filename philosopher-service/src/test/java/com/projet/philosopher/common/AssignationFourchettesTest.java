package com.projet.philosopher.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AssignationFourchettesTest {

    private static final int N = 5;

    // Valeurs attendues pour toute la table, tour de table compris (philoId=1)
    @ParameterizedTest(name = "philoId={0} -> [droite={1}, gauche={2}]")
    @CsvSource({
        "1, 4, 0",
        "2, 0, 1",
        "3, 1, 2",
        "4, 2, 3",
        "5, 3, 4"
    })
    void philosopheAvecFourchettesAdjacentes(int philoId, int droite, int gauche) {
        assertThat(ForkAssignment.forksOf(philoId, N)).containsExactly(droite, gauche);
    }

    // Contrôle indépendant du tableau, pour plusieurs tailles de table (dont N=2)
    @ParameterizedTest(name = "table de {0} philosophes")
    @ValueSource(ints = {2, 3, 5, 8})
    void philosophesVoisinsAvecUniqueFourchetteCommune(int n) {
        for (int philoId = 1; philoId <= n; philoId++) {
            int suivant = (philoId % n) + 1;
            List<Integer> moi = ForkAssignment.forksOf(philoId, n);
            List<Integer> lui = ForkAssignment.forksOf(suivant, n);

            assertThat(moi.get(0)).isNotEqualTo(moi.get(1));
            assertThat(moi.get(1)).isEqualTo(lui.get(0)); // ma gauche = sa droite
        }
    }

    @ParameterizedTest(name = "philoId={0} est invalide")
    @ValueSource(ints = {0, 6})
    void philosopheHorsBornes(int philoId) {
        assertThatThrownBy(() -> ForkAssignment.forksOf(philoId, N))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest(name = "N={0} est invalide")
    @ValueSource(ints = {0, 1})
    void nombrePhilosopheInsuffisant(int n) {
        assertThatThrownBy(() -> ForkAssignment.forksOf(1, n))
                .isInstanceOf(IllegalArgumentException.class);
    }
}