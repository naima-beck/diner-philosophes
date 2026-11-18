package com.projet.monitor.state;

import com.projet.monitor.model.PhilosopherInfo;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RosterTest {

    @Test
    void of_creeNPhilosophesNumerotesDe1aN() {
        List<PhilosopherInfo> roster = Roster.of(8);
        assertEquals(8, roster.size());
        for (int i = 0; i < 8; i++) {
            assertEquals(i + 1, roster.get(i).id());
        }
    }

    @Test
    void of_nomsDistinctsMemeAuDelaDeLaListe() {
        List<PhilosopherInfo> roster = Roster.of(8);
        assertEquals(8, roster.stream().map(PhilosopherInfo::name).distinct().count());
    }

    @Test
    void hypatieEstBienOrthographiee() {
        assertEquals("Hypatie d'Alexandrie", Roster.defaultFive().get(2).name());
    }

    @Test
    void of_refuseMoinsDeDeuxPhilosophes() {
        assertThrows(IllegalArgumentException.class, () -> Roster.of(1));
    }
}
