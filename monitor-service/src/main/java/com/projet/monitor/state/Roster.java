package com.projet.monitor.state;

import com.projet.monitor.model.PhilosopherInfo;

import java.util.List;

/**
 * La liste des philosophes connus du moniteur.
 * Pour l'instant codée en dur (5 philosophes, mêmes avatars que le dashboard).
 * Le jour où N devient configurable, c'est ici qu'on lira PHILO_COUNT.
 */
public final class Roster {

    private Roster() {
    }

    public static List<PhilosopherInfo> defaultFive() {
        return List.of(
                new PhilosopherInfo(1, "Hannah Arendt", "assets/philo-1.png"),
                new PhilosopherInfo(2, "Angela Davis", "assets/philo-2.png"),
                new PhilosopherInfo(3, "Hypathie dAlexandrie", "assets/philo-3.png"),
                new PhilosopherInfo(4, "Platon", "assets/philo-6.png"),
                new PhilosopherInfo(5, "Aristote", "assets/philo-5.png"));
    }
}
