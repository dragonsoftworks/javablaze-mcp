package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Entity graph attribute paths and named attribute nodes credit the fields they name. */
class EntityGraphTest {

    private static final String SAMPLE =
            """
            package app;
            import jakarta.persistence.*;
            import java.util.*;
            import org.springframework.data.jpa.repository.JpaRepository;
            import org.springframework.data.jpa.repository.EntityGraph;
            @Entity class Purchase { @Id Long id; @ManyToOne Customer customer; @OneToMany List<Item> items; String state; }
            @Entity class Customer { @Id Long id; @ManyToOne Region region; }
            @Entity class Region { @Id Long id; }
            @Entity class Item { @Id Long id; }
            interface PurchaseRepository extends JpaRepository<Purchase, Long> {
                @EntityGraph(attributePaths = {"customer.region", "items"}) List<Purchase> findByState(String state);
            }
            """;

    private static Grammar project(Path root, String source) throws Exception {
        Fixtures.write(root, "src/main/java/app/R.java", source);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void theSampleEntityGraphCreditsEveryNamedField(@TempDir Path root) throws Exception {
        Grammar g = project(root, SAMPLE);
        for (String target :
                new String[] {"Purchase.customer", "Purchase.items", "Customer.region"}) {
            String out = FlatRows.of(g.answer("used_by " + target));
            assertTrue(out.contains("PurchaseRepository.findByState"), target + "\n" + out);
            assertTrue(out.contains("[by name]"), target + "\n" + out);
        }
    }

    @Test
    void namedEntityGraphAttributeNodesCreditTheFieldsToo(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import jakarta.persistence.*;
                import java.util.*;
                import org.springframework.data.jpa.repository.JpaRepository;
                import org.springframework.data.jpa.repository.EntityGraph;
                @Entity
                @NamedEntityGraph(name = "Purchase.detail", attributeNodes = {
                    @NamedAttributeNode("customer.region"),
                    @NamedAttributeNode(value = "items")
                })
                class Purchase { @Id Long id; @ManyToOne Customer customer; @OneToMany List<Item> items; }
                @Entity class Customer { @Id Long id; @ManyToOne Region region; }
                @Entity class Region { @Id Long id; }
                @Entity class Item { @Id Long id; }
                interface PurchaseRepository extends JpaRepository<Purchase, Long> {
                    @EntityGraph("Purchase.detail") List<Purchase> findByState(String state);
                }
                """;
        Grammar g = project(root, source);
        for (String target :
                new String[] {"Purchase.customer", "Purchase.items", "Customer.region"}) {
            String out = FlatRows.of(g.answer("used_by " + target));
            assertTrue(out.contains("PurchaseRepository.findByState"), target + "\n" + out);
            assertTrue(out.contains("[by name]"), target + "\n" + out);
        }
    }

    @Test
    void anUnknownPathDoesNotCreditAnotherField(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import jakarta.persistence.*;
                import org.springframework.data.jpa.repository.JpaRepository;
                import org.springframework.data.jpa.repository.EntityGraph;
                @Entity class Purchase { @Id Long id; Purchase owner; }
                interface PurchaseRepository extends JpaRepository<Purchase, Long> {
                    @EntityGraph(attributePaths = {"owner.missing"}) Purchase findByState(String s);
                }
                """;
        Grammar g = project(root, source);
        String out = FlatRows.of(g.answer("used_by Purchase.owner"));
        assertTrue(out.contains("PurchaseRepository.findByState"), out);
        assertFalse(out.contains("missing"), out);
    }
}
