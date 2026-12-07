package com.projet.philosopher.masterworker.degrees;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Graphes aléatoires reproductibles (même graine = même graphe) pour les tests et les mesures. */
final class GraphGenerator {

    record Graph(List<String> nodes, List<List<String>> edges) {}

    static Graph random(int nodeCount, int edgeCount, long seed) {
        Random rnd = new Random(seed);
        List<String> nodes = new ArrayList<>(nodeCount);
        for (int i = 0; i < nodeCount; i++) nodes.add("n" + i);
        List<List<String>> edges = new ArrayList<>(edgeCount);
        for (int e = 0; e < edgeCount; e++) {
            edges.add(List.of(nodes.get(rnd.nextInt(nodeCount)), nodes.get(rnd.nextInt(nodeCount))));
        }
        return new Graph(nodes, edges);
    }

    private GraphGenerator() {}
}
