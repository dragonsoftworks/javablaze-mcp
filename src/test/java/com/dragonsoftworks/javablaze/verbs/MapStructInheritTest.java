package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** What a MapStruct method takes from the method whose configuration it inherits. */
class MapStructInheritTest {

    private static final String MAPPER = "import org.mapstruct.*;\n";

    @Test
    void anInheritedExpressionIsReadInTheMethodThatInheritsIt(@TempDir Path root) throws Exception {
        write(root, "b/In.java", "package b; class In { String nickname; }");
        write(root, "b/Out.java", "package b; class Out { String tag; }");
        write(
                root,
                "b/Tags.java",
                "package b; class Tags { static String of(String v) { return v; }"
                        + " static String own(String v) { return v; } }");
        write(
                root,
                "b/Base.java",
                "package b; "
                        + MAPPER
                        + "interface Base {\n"
                        + "  @Mapping(target = \"tag\", expression ="
                        + " \"java(Tags.of(in.nickname))\")\n"
                        + "  Out toOut(In in);\n"
                        + "}");
        write(
                root,
                "b/OutMapper.java",
                "package b; "
                        + MAPPER
                        + "@Mapper interface OutMapper extends Base {\n"
                        + "  @InheritConfiguration(name = \"toOut\")\n"
                        + "  void fill(In other, @MappingTarget Out out);\n"
                        + "  @InheritConfiguration(name = \"toOut\")\n"
                        + "  @Mapping(target = \"tag\", expression ="
                        + " \"java(Tags.own(in.nickname))\")\n"
                        + "  void refill(In in, @MappingTarget Out out);\n"
                        + "  @InheritConfiguration(name = \"toOut\")\n"
                        + "  void again(In in, @MappingTarget Out out);\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String of = g.answer("used_by b.Tags.of");
        assertTrue(of.contains("Base.toOut"), of);
        assertTrue(of.contains("OutMapper.again"), of);
        assertFalse(of.contains("OutMapper.refill"), of);
        // the parameter has another name, so the expression does not compile there
        String nickname = g.answer("used_by b.In.nickname");
        assertTrue(nickname.contains("OutMapper.again"), nickname);
        assertFalse(nickname.contains("OutMapper.fill"), nickname);
        assertTrue(g.answer("used_by b.Tags.own").contains("OutMapper.refill"));
    }

    private static void write(Path root, String path, String text) throws Exception {
        Fixtures.write(root, "src/main/java/" + path, text);
    }
}
