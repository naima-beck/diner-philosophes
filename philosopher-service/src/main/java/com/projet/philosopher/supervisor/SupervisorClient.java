package com.projet.philosopher.supervisor;

import java.util.List;

/**
 * Appels du philosophe au superviseur (CONTRACT.md §4). Interface séparée pour pouvoir tester
 * la boucle avec un faux superviseur en mémoire, sans réseau.
 */
public interface SupervisorClient {

    /** POST /forks/{forkId}/acquire : true si la fourchette est accordée. */
    boolean acquire(int forkId);

    /** POST /forks/acquire-both : true si les deux fourchettes sont accordées d'un coup (tout ou rien). */
    boolean acquireBoth(List<Integer> forks);

    /** POST /forks/{forkId}/release. */
    void release(int forkId);
}
