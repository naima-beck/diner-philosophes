package com.projet.monitor.state;

import com.projet.monitor.model.PhilosopherInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * La liste des philosophes connus du moniteur, construite à partir de PHILO_COUNT.
 * Les noms et avatars sont réutilisés en boucle au-delà de la liste ci-dessous.
 */
public final class Roster {

    private static final String[] NAMES = {
            "Hannah Arendt", "Angela Davis", "Hypatie d'Alexandrie", "Platon", "Aristote", "Simone de Beauvoir"};
    private static final int[] AVATARS = {1, 2, 3, 6, 5, 4};

    private Roster() {
    }

    /** Les philosophes 1..n (n >= 2, comme dans ForkAssignment côté philosophe). */
    public static List<PhilosopherInfo> of(int n) {
        if (n < 2) {
            throw new IllegalArgumentException("Il faut au moins 2 philosophes : " + n);
        }
        List<PhilosopherInfo> list = new ArrayList<>(n);
        for (int id = 1; id <= n; id++) {
            int i = (id - 1) % NAMES.length;
            String name = id <= NAMES.length ? NAMES[i] : NAMES[i] + " " + id;
            list.add(new PhilosopherInfo(id, name, "assets/philo-" + AVATARS[i] + ".png"));
        }
        return List.copyOf(list);
    }

    public static List<PhilosopherInfo> defaultFive() {
        return of(5);
    }
}
