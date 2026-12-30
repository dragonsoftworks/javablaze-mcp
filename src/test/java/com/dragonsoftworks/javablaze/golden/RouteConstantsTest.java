package com.dragonsoftworks.javablaze.golden;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RouteConstantsTest {

    @Test
    void staticImportConstantResolves() throws Exception {
        try (FixtureProject project = FixtureProject.open("route-static")) {
            String r = project.grammar().answer("entry_points");
            assertTrue(r.contains("GET /api/a"), r);
            assertTrue(r.contains("GET /api/api/b"), r);
            assertFalse(r.contains("/c"), r);
        }
    }

    @Test
    void constantBuiltFromAnotherClassResolvesAndCyclesDoNot() throws Exception {
        try (FixtureProject project = FixtureProject.open("route-chain")) {
            String r = project.grammar().answer("entry_points");
            assertTrue(r.contains("GET /base/y/x"), r);
            assertFalse(r.contains("GET /k"), r);
            assertFalse(r.contains("ChainController.broken"), r);
            assertFalse(r.contains("ChainController.cycle"), r);
            assertFalse(r.contains("GET /a ->") || r.contains("GET /b ->"), r);
        }
    }

    @Test
    void sameNamedConstantClassesInTwoPackagesBothResolve() throws Exception {
        try (FixtureProject project = FixtureProject.open("route-dup")) {
            String r = project.grammar().answer("entry_points");
            assertTrue(r.contains("GET /api/alpha/items/{id}"), r);
            assertTrue(r.contains("GET /api/beta/things"), r);
        }
    }

    @Test
    void unknownQualifiedClassDoesNotFallBackToALastNameMatch() throws Exception {
        try (FixtureProject project = FixtureProject.open("route-qualified")) {
            String r = project.grammar().answer("entry_points");
            assertFalse(r.contains("LinkedController.x"), r);
            assertFalse(r.contains("/base/x"), r);
        }
    }
}
