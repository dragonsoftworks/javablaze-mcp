package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ToolDescriptionTest {
    @Test
    void everyVerbHasDescriptionWithExample() {
        for (Tool t : Tool.values()) {
            String d = t.description();
            assertTrue(d.length() > 40, t.word());
            assertTrue(d.contains("Example"), t.word() + " has no example");
            assertTrue(d.contains("`" + t.word() + "("), t.word() + " example does not use the verb");
        }
    }
}
