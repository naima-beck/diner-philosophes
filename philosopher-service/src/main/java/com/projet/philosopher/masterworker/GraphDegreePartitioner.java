package com.projet.philosopher.masterworker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class GraphDegreePartitioner {

    private GraphDegreePartitioner() {}

    public record PartitionSlice(int partition, List<String> nodes, List<List<String>> edges) {}

    /**
     * Découpe le graphe en {@code workerCount} partitions.
     * Chaque arête [u, v] est attribuée uniquement à la partition de son nœud source u
     * afin d'éviter tout double comptage (CONTRACT.md §6).
     */
    public static List<PartitionSlice> partition(
            List<String> inputNodes,
            List<List<String>> inputEdges,
            int workerCount
    ) {
        if (workerCount <= 0) {
            throw new IllegalArgumentException("workerCount doit être > 0");
        }
        List<List<String>> safeEdges = inputEdges == null ? List.of() : inputEdges;
        Set<String> allNodesSet = new LinkedHashSet<>();
        if (inputNodes != null) {
            for (String n : inputNodes) {
                if (n != null && !n.isBlank()) {
                    allNodesSet.add(n);
                }
            }
        }
        for (List<String> edge : safeEdges) {
            if (edge == null || edge.size() != 2 || edge.get(0) == null || edge.get(1) == null) {
                throw new IllegalArgumentException("Chaque arête doit contenir exactement 2 sommets");
            }
            allNodesSet.add(edge.get(0));
            allNodesSet.add(edge.get(1));
        }

        List<String> allNodes = new ArrayList<>(allNodesSet);
        Map<String, Integer> nodeToPartition = new LinkedHashMap<>();
        List<List<String>> nodesByPartition = new ArrayList<>(workerCount);
        List<List<List<String>>> edgesByPartition = new ArrayList<>(workerCount);

        for (int p = 0; p < workerCount; p++) {
            nodesByPartition.add(new ArrayList<>());
            edgesByPartition.add(new ArrayList<>());
        }

        for (int i = 0; i < allNodes.size(); i++) {
            String node = allNodes.get(i);
            int p = i % workerCount;
            nodeToPartition.put(node, p);
            nodesByPartition.get(p).add(node);
        }

        for (List<String> edge : safeEdges) {
            String u = edge.get(0);
            int p = nodeToPartition.get(u);
            edgesByPartition.get(p).add(List.of(edge.get(0), edge.get(1)));
        }

        List<PartitionSlice> slices = new ArrayList<>(workerCount);
        for (int p = 0; p < workerCount; p++) {
            slices.add(new PartitionSlice(
                    p,
                    Collections.unmodifiableList(nodesByPartition.get(p)),
                    Collections.unmodifiableList(edgesByPartition.get(p))
            ));
        }
        return slices;
    }

    /**
     * Calcule les degrés locaux sur une partition donnée.
     */
    public static Map<String, Integer> computeLocalDegrees(List<String> nodes, List<List<String>> edges) {
        Map<String, Integer> degrees = new LinkedHashMap<>();
        if (nodes != null) {
            for (String n : nodes) {
                degrees.putIfAbsent(n, 0);
            }
        }
        if (edges != null) {
            for (List<String> edge : edges) {
                if (edge == null || edge.size() != 2) {
                    continue;
                }
                String u = edge.get(0);
                String v = edge.get(1);
                if (u.equals(v)) {
                    degrees.merge(u, 1, Integer::sum);
                } else {
                    degrees.merge(u, 1, Integer::sum);
                    degrees.merge(v, 1, Integer::sum);
                }
            }
        }
        return degrees;
    }
}