package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class OverviewTest {

    @Test
    void ruleFailuresShowOnlyWhenThereAreSome() {
        assertEquals("", Overview.failures(0));
        assertEquals("rule failures 2\n", Overview.failures(2));
    }

    @Test
    void aCleanIndexPrintsNoRuleFailures(@TempDir Path root) throws Exception {
        Fixtures.write(root, "A.java", "class Alpha {}");
        assertFalse(
                new Grammar(SourceIndex.build(root, 1))
                        .answer("overview")
                        .contains("rule failures"));
    }
}
