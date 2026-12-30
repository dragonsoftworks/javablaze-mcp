package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A record pattern calls the accessor of each component it matches. */
class RecordPatternTest {

    private static Grammar project(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Shape.java",
                "package p; public interface Shape {\n"
                        + "  record Circle(double radius) implements Shape {}\n"
                        + "  record Point(int x, int y) {}\n"
                        + "  record Line(Point from, int width) implements Shape {\n"
                        + "    public int width() { return width; } } }");
        Fixtures.write(
                root,
                "q/Use.java",
                "package q; import p.Shape; import p.Shape.*;\n"
                    + "@Entity class Use {\n"
                    + "  double area(Shape s) {\n"
                    + "    return switch (s) { case Circle(var r) -> r * r; default -> 0; }; }\n"
                    + "  boolean start(Object s) {\n"
                    + "    return s instanceof Shape.Line(Point(int x, var y), _); }\n"
                    + "}");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void usedByAComponentListsThePatternsThatMatchIt(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        for (String[] e :
                new String[][] {
                    {"Circle.radius", "Use.area"},
                    {"Point.x", "Use.start"},
                    {"Point.y", "Use.start"},
                    {"Line.from", "Use.start"},
                    {"Line.width", "Use.start"}
                }) {
            String users = g.answer("used_by " + e[0]);
            assertTrue(users.contains(e[1]), e[0] + "\n" + users);
        }
        assertFalse(g.answer("used_by Circle.radius").contains("Use.start"));
        String calls = g.answer("calls Use.area");
        assertTrue(calls.contains("radius"), calls);
        String unused = g.answer("unused");
        assertFalse(unused.contains("width") || unused.contains("radius"), unused);
    }
}
