package com.um.payung;

import com.um.payung.models.CampusEdge;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

/**
 * Stand-alone router implementing Dijkstra's Algorithm for campus navigation.
 * Accounts for dynamic edge blockages (e.g., floods, fallen trees).
 */
public class CampusRouter {

    public static class PathResult {
        private final List<String> pathNodeIds;
        private final double totalDistanceMeters;

        public PathResult(List<String> pathNodeIds, double totalDistanceMeters) {
            this.pathNodeIds = pathNodeIds;
            this.totalDistanceMeters = totalDistanceMeters;
        }

        public List<String> getPathNodeIds() {
            return pathNodeIds;
        }

        public double getTotalDistanceMeters() {
            return totalDistanceMeters;
        }

        public boolean isPathFound() {
            return pathNodeIds != null && !pathNodeIds.isEmpty();
        }
    }

    private static class NodeDistance implements Comparable<NodeDistance> {
        final String nodeId;
        final double distance;

        NodeDistance(String nodeId, double distance) {
            this.nodeId = nodeId;
            this.distance = distance;
        }

        @Override
        public int compareTo(NodeDistance o) {
            return Double.compare(this.distance, o.distance);
        }
    }

    private final Map<String, List<CampusEdge>> adjacencyList = new HashMap<>();

    public CampusRouter() {}

    public CampusRouter(CampusGraphParser.GraphData graphData) {
        if (graphData != null && graphData.edges != null) {
            buildAdjacencyList(graphData.edges);
        }
    }

    public CampusRouter(List<CampusEdge> edges) {
        if (edges != null) {
            buildAdjacencyList(edges);
        }
    }

    public void buildAdjacencyList(List<CampusEdge> edges) {
        adjacencyList.clear();
        if (edges == null) return;
        for (CampusEdge edge : edges) {
            addEdge(edge);
        }
    }

    public Set<String> largestConnectedNetwork() {
        Set<String> visited = new HashSet<>();
        Set<String> largest = Collections.emptySet();
        for (String first : adjacencyList.keySet()) {
            if (!visited.add(first)) continue;
            Set<String> component = new HashSet<>();
            ArrayDeque<String> remaining = new ArrayDeque<>();
            remaining.add(first);
            while (!remaining.isEmpty()) {
                String node = remaining.removeFirst();
                component.add(node);
                for (CampusEdge edge : adjacencyList.getOrDefault(node, Collections.emptyList())) {
                    if (visited.add(edge.getToNodeId())) remaining.addLast(edge.getToNodeId());
                }
            }
            if (component.size() > largest.size()) largest = component;
        }
        return largest;
    }

    public void addEdge(CampusEdge edge) {
        if (edge == null || edge.getFromNodeId() == null || edge.getToNodeId() == null) {
            return;
        }

        // Add directed edge A -> B
        adjacencyList.computeIfAbsent(edge.getFromNodeId(), k -> new ArrayList<>()).add(edge);

        // Add reverse edge B -> A delegating blockage state to original edge
        CampusEdge reverseEdge = new CampusEdge(
                edge.getEdgeId() + "_rev",
                edge.getToNodeId(),
                edge.getFromNodeId(),
                edge.getWeightMeters()
        ) {
            @Override
            public boolean isBlocked() {
                return edge.isBlocked();
            }
        };
        adjacencyList.computeIfAbsent(edge.getToNodeId(), k -> new ArrayList<>()).add(reverseEdge);
    }

    /**
     * Finds the shortest path using Dijkstra's algorithm.
     * Blocked edges (isBlocked == true) are ignored.
     *
     * @param startNodeId starting node ID
     * @param endNodeId   destination node ID
     * @return PathResult containing ordered list of node IDs and total path distance
     */
    public PathResult findShortestPath(String startNodeId, String endNodeId) {
        if (startNodeId == null || endNodeId == null) {
            return new PathResult(Collections.emptyList(), Double.POSITIVE_INFINITY);
        }

        if (startNodeId.equals(endNodeId)) {
            return new PathResult(Collections.singletonList(startNodeId), 0.0);
        }

        Map<String, Double> distances = new HashMap<>();
        Map<String, String> previousNodes = new HashMap<>();
        PriorityQueue<NodeDistance> pq = new PriorityQueue<>();

        distances.put(startNodeId, 0.0);
        pq.add(new NodeDistance(startNodeId, 0.0));

        while (!pq.isEmpty()) {
            NodeDistance current = pq.poll();
            if (current == null) break;

            String u = current.nodeId;
            double distU = current.distance;

            if (u.equals(endNodeId)) {
                break;
            }

            Double currentKnownDist = distances.get(u);
            if (currentKnownDist != null && distU > currentKnownDist) {
                continue;
            }

            List<CampusEdge> neighbors = adjacencyList.get(u);
            if (neighbors == null) continue;

            for (CampusEdge edge : neighbors) {
                // Skip blocked edges (e.g. flooded road, fallen tree)
                if (edge.isBlocked()) {
                    continue;
                }

                String v = edge.getToNodeId();
                double weight = edge.getWeightMeters();
                double newDist = distU + weight;

                Double distV = distances.get(v);
                double currentDistV = distV != null ? distV : Double.POSITIVE_INFINITY;

                if (newDist < currentDistV) {
                    distances.put(v, newDist);
                    previousNodes.put(v, u);
                    pq.add(new NodeDistance(v, newDist));
                }
            }
        }

        Double endDistance = distances.get(endNodeId);
        if (endDistance == null || endDistance == Double.POSITIVE_INFINITY) {
            return new PathResult(Collections.emptyList(), Double.POSITIVE_INFINITY);
        }

        // Reconstruct path
        List<String> path = new ArrayList<>();
        String curr = endNodeId;
        while (curr != null) {
            path.add(curr);
            curr = previousNodes.get(curr);
        }
        Collections.reverse(path);

        return new PathResult(path, endDistance);
    }
}
