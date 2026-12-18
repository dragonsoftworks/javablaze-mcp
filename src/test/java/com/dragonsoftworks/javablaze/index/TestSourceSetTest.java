package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class TestSourceSetTest {

    @Test
    void aSourceSetNamedForTestsIsTestCode() {
        assertTrue(Sources.isTest("app/src/test/java/A.java"));
        assertTrue(Sources.isTest("app/src/integration-test/java/A.java"));
        assertTrue(Sources.isTest("app/src/testFixtures/java/A.java"));
    }

    @Test
    void mainSourcesAreNotTestCode() {
        assertFalse(Sources.isTest("app/src/main/java/A.java"));
        assertFalse(Sources.isTest("app/src/main/java/contest/A.java"));
    }
}
