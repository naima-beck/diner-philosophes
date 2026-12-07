package com.projet.philosopher.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PhilosopherModeTest {

    @Test
    void lesCinqModesDuContratSontAcceptes() {
        for (String m : PhilosopherMode.ALL) {
            assertEquals(m, PhilosopherMode.validate(m));
        }
    }

    @Test
    void laCasseEtLesEspacesNeComptentPas() {
        assertEquals("supervisor-lock", PhilosopherMode.validate(" Supervisor-Lock "));
    }

    @Test
    void unModeInconnuEmpecheLeDemarrage() {
        assertThrows(IllegalArgumentException.class, () -> PhilosopherMode.validate("tokens"));
        assertThrows(IllegalArgumentException.class, () -> PhilosopherMode.validate(""));
    }
}
