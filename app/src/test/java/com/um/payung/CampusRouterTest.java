package com.um.payung;

import com.um.payung.models.CampusEdge;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Unit test suite for CampusRouter implementing Dijkstra's Algorithm
 * and verifying detour behavior when edges are marked as blocked (isBlocked = true).
 */
public class CampusRouterTest {

    private CampusRouter router;
    private CampusEdge directEdge;
    private CampusEdge detourEdge1;
    private CampusEdge detourEdge2;

    @Before
    public void setUp() {
        /*
         * Graph Topology:
         *
         *  [NodeA] ------- Direct Edge (weight: 4.0) -------> [NodeB]
         *     \                                                  /
         *      \-- Detour Edge 1 (5.0) -> [NodeC] -- Detour 2 (5.0)-/
         *
         * Direct path A -> B (weight: 4.0) is strictly shorter.
         * When directEdge isBlocked = true, router must take detour A -> C -> B (weight: 10.0).
         */
        List<CampusEdge> edges = new ArrayList<>();
        directEdge = new CampusEdge("edge_A_B", "NodeA", "NodeB", 4.0);
        detourEdge1 = new CampusEdge("edge_A_C", "NodeA", "NodeC", 5.0);
        detourEdge2 = new CampusEdge("edge_C_B", "NodeC", "NodeB", 5.0);

        edges.add(directEdge);
        edges.add(detourEdge1);
        edges.add(detourEdge2);

        router = new CampusRouter(edges);
    }

    @Test
    public void testShortestPathWhenNoBlockage() {
        // Direct route A -> B should be taken (distance = 4.0)
        CampusRouter.PathResult result = router.findShortestPath("NodeA", "NodeB");

        assertTrue("Path should be found", result.isPathFound());
        assertEquals("Total distance should be 4.0", 4.0, result.getTotalDistanceMeters(), 0.001);
        assertEquals("Path should be NodeA -> NodeB", Arrays.asList("NodeA", "NodeB"), result.getPathNodeIds());
    }

    @Test
    public void testDetourWhenDirectEdgeIsBlocked() {
        // Mark direct edge as blocked (e.g. flood or fallen tree)
        directEdge.setBlocked(true);

        CampusRouter.PathResult result = router.findShortestPath("NodeA", "NodeB");

        assertTrue("Path should still be found via detour", result.isPathFound());
        assertEquals("Total distance should be 10.0 (5.0 + 5.0)", 10.0, result.getTotalDistanceMeters(), 0.001);
        assertEquals("Path should take detour NodeA -> NodeC -> NodeB",
                Arrays.asList("NodeA", "NodeC", "NodeB"), result.getPathNodeIds());
    }

    @Test
    public void testNoPathAvailableWhenAllRoutesBlocked() {
        // Mark both direct edge and detour edges as blocked
        directEdge.setBlocked(true);
        detourEdge1.setBlocked(true);

        CampusRouter.PathResult result = router.findShortestPath("NodeA", "NodeB");

        assertFalse("Path should not be found when all routes are blocked", result.isPathFound());
        assertEquals("Distance should be POSITIVE_INFINITY when blocked",
                Double.POSITIVE_INFINITY, result.getTotalDistanceMeters(), 0.001);
        assertTrue("Node list should be empty", result.getPathNodeIds().isEmpty());
    }

    @Test
    public void testDynamicUnblockingRestoresShortestPath() {
        // Block direct edge first
        directEdge.setBlocked(true);
        CampusRouter.PathResult result1 = router.findShortestPath("NodeA", "NodeB");
        assertEquals("Should use detour", Arrays.asList("NodeA", "NodeC", "NodeB"), result1.getPathNodeIds());

        // Unblock direct edge
        directEdge.setBlocked(false);
        CampusRouter.PathResult result2 = router.findShortestPath("NodeA", "NodeB");
        assertEquals("Should restore direct path", Arrays.asList("NodeA", "NodeB"), result2.getPathNodeIds());
        assertEquals("Distance should be 4.0", 4.0, result2.getTotalDistanceMeters(), 0.001);
    }
}
