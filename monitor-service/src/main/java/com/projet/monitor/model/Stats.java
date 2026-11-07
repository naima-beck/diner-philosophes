package com.projet.monitor.model;

/**
 * Statistiques affichées par le dashboard.
 *
 * @param maxWait    plus longue attente mesurée entre HUNGRY et EATING, en secondes
 * @param violations nombre de fois où l'exclusion mutuelle a été violée (doit rester à 0)
 */
public record Stats(int totalMeals, double maxWait, int violations) {
}
