package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** A nested type is known by every name Java gives it; one of another package is not. */
class NestedTypeNamesTest {

    @TempDir Path root;

    @BeforeEach
    void nestedTypes() throws Exception {
        Fixtures.write(
                root,
                "q/Base.java",
                """
                package q;
                public class Base {
                  public static class Head { public void lift() {} }
                  public class Part { public Part() {} }
                }
                """);
        Fixtures.write(
                root,
                "q/Sheet.java",
                """
                package q;
                public class Sheet extends Base {
                  public static class Row { public void paint() {} }
                }
                """);
    }

    private List<String> rows(String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(String::strip)
                .toList();
    }

    @Test
    void importsBringInNestedAndInheritedTypes() throws Exception {
        Fixtures.write(
                root,
                "p/Star.java",
                "package p; import static q.Sheet.*; class Star {\n"
                        + "  void run(Row r, Head h) {\n    r.paint();\n    h.lift();\n  }\n}");
        Fixtures.write(
                root,
                "p/Demand.java",
                "package p; import q.Sheet.*; class Demand {\n"
                        + "  void run(Row r, Head h) {\n    r.paint();\n    h.lift();\n  }\n}");
        Fixtures.write(
                root,
                "p/One.java",
                "package p; import static q.Sheet.Head; class One {\n"
                        + "  void run(Head h, q.Sheet.Head full) {\n    h.lift();\n"
                        + "    full.lift();\n  }\n}");
        assertEquals(
                List.of("p/Star.java:3  Sheet.Row.paint()", "p/Star.java:4  Base.Head.lift()"),
                rows("calls Star.run"));
        assertEquals(
                List.of("p/Demand.java:3  Sheet.Row.paint()", "p/Demand.java:4  Base.Head.lift()"),
                rows("calls Demand.run"));
        assertEquals(
                List.of("p/One.java:3  Base.Head.lift() x2  [also :4]"), rows("calls One.run"));
    }

    @Test
    void aTypeInheritsWhatIsNestedFarAbove() throws Exception {
        Fixtures.write(
                root,
                "p/Mine.java",
                """
                package p;
                class Mine extends q.Sheet {
                  static class Deep extends Mine {
                    void run(Head h, Mine mine) {
                      h.lift();
                      mine.new Part();
                    }
                  }
                }
                """);
        assertEquals(
                List.of("p/Mine.java:5  Base.Head.lift()", "p/Mine.java:6  Base.Part.<init>()"),
                rows("calls Mine.Deep.run"));
    }

    @Test
    void aGeneratedGetterGivesTheNestedTypeItsFieldHas() throws Exception {
        Fixtures.write(
                root,
                "p/View.java",
                "package p; import q.*; @lombok.Data class View { private Sheet.Row row; }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; class Use {\n  void run(View v) {\n    v.getRow().paint();\n  }\n}");
        assertEquals(
                List.of("p/Use.java:3  Sheet.Row.paint()", "p/Use.java:3  View.getRow()"),
                rows("calls Use.run"));
    }

    @Test
    void aLibraryTypeIsNotItsNamesakeInAnotherPackage() throws Exception {
        Fixtures.write(
                root,
                "p/Page.java",
                """
                package p;
                import ext.ui.*;
                class Page {
                  Row row;
                  void run(Table.Head head) {
                    row.paint();
                    new Row().paint();
                    head.lift();
                    rows().forEach(r -> r.paint());
                    own();
                  }
                  java.util.List<Row> rows() { return null; }
                  void own() {}
                }
                """);
        assertEquals(
                List.of("p/Page.java:9  Page.rows()", "p/Page.java:10  Page.own()"),
                rows("calls Page.run"));
        assertEquals(List.of(), rows("used_by Sheet.Row.paint, Base.Head.lift"));
    }
}
