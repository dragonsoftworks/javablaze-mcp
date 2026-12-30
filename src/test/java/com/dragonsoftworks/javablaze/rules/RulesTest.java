package com.dragonsoftworks.javablaze.rules;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.dragonsoftworks.javablaze.model.Rule;

import org.junit.jupiter.api.Test;

import java.util.List;

class RulesTest {

    @Test
    void shippedTablesOwnEachNameOnce() {
        assertDoesNotThrow(() -> Rules.checked(Rules.TABLES));
    }

    @Test
    void oneFqnInTwoRuleFilesFails() {
        List<Rule> one = List.of(Rule.base(List.of("a.b.Path"), List.of("value")));
        List<Rule> two = List.of(Rule.subPath(List.of("a.b.Path"), List.of("value"), false));
        assertThrows(IllegalStateException.class, () -> Rules.checked(List.of(one, two)));
        assertDoesNotThrow(() -> Rules.checked(List.of(List.of(one.get(0), two.get(0)))));
    }
}
