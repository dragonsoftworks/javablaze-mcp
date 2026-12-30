package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

class LambdaTypingTest {

    private static Grammar project(Path root, String use) throws Exception {
        Fixtures.write(root, "p/Spec.java", "package p; public class Spec { void publish() {} }");
        Fixtures.write(root, "p/Other.java", "package p; public class Other { void publish() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; import java.util.*; import java.util.stream.*;\n" + use);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void collectionLambdaParamTakesTheDeclaredElementType(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  List<Spec> specs;\n"
                                + "  void a() { specs.forEach(s -> s.publish()); }\n"
                                + "}");
        assertTrue(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:4"));
        assertFalse(FlatRows.of(g.answer("used_by Other.publish")).contains("Use.java:4"));
    }

    @Test
    void mapLambdaParamsTakeKeyAndValueTypes(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  void a(Map<Other, Spec> m) {\n"
                                + "    m.forEach((k, v) -> { k.publish(); v.publish(); });\n"
                                + "  }\n"
                                + "}");
        assertTrue(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:4"));
        assertTrue(FlatRows.of(g.answer("used_by Other.publish")).contains("Use.java:4"));
    }

    @Test
    void optionalAndStreamLambdaParams(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  void a(Optional<Spec> o) { o.ifPresent(s -> s.publish()); }\n"
                                + "  void b(Stream<Other> t) { t.forEach(x -> x.publish()); }\n"
                                + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        assertTrue(spec.contains("Use.java:3") && !spec.contains("Use.java:4"));
        assertTrue(other.contains("Use.java:4") && !other.contains("Use.java:3"));
    }

    @Test
    void anArgumentThatNamesNoSourceTypeStaysSilent(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use<E> {\n"
                                + "  void a(List<E> es, List<String> ss) {\n"
                                + "    es.forEach(e -> e.publish());\n"
                                + "    ss.forEach(s -> s.publish());\n"
                                + "  }\n"
                                + "}");
        assertFalse(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:4"));
        assertFalse(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:5"));
    }

    @Test
    void methodReferenceOnATypeNameIsTyped(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  void a(List<Spec> l) { l.forEach(Spec::publish); }\n"
                                + "}");
        assertTrue(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:3"));
        assertFalse(FlatRows.of(g.answer("used_by Other.publish")).contains("Use.java:3"));
    }

    @Test
    void publisherLambdaParamsTakeTheElementThroughTheChain(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                            + "  Mono<Spec> find(String id) { return null; }\n"
                            + "  Flux<Other> all() { return null; }\n"
                            + "  void a() { find(\"a\").filter(x -> true).doOnNext(s ->"
                            + " s.publish()); }\n"
                            + "  void b() { all().map(o -> o).flatMap(o -> find(\"b\"))\n"
                            + "      .switchIfEmpty(null).map(s -> { s.publish(); return s; }); }\n"
                            + "  void c() { find(\"c\").flatMapMany(s -> all()).next()\n"
                            + "      .subscribe(o -> o.publish(), e -> e.publish()); }\n"
                            + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        assertTrue(spec.contains("Use.java:5") && spec.contains("Use.java:7"), spec);
        assertFalse(spec.contains("Use.java:9"), spec);
        assertTrue(other.contains("Use.java:9"), other);
        assertFalse(other.contains("x2") || other.contains("Use.java:5"), other);
        assertFalse(other.contains("Use.java:7"), other);
    }

    @Test
    void aReceiversTypeArgumentsReachItsMembers(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Holder<T> { T field; T value() { return field; }\n"
                                + "  void ifThere(java.util.function.Consumer<T> c) {} }\n"
                                + "class Base<T> { T first() { return null; } }\n"
                                + "class Middle<A, B> extends Base<B> {}\n"
                                + "class Specs extends Middle<Other, Spec> {}\n"
                                + "class Use {\n"
                                + "  Holder<Spec> held; Specs specs; Holder<Other> not;\n"
                                + "  void a() { held.value().publish(); }\n"
                                + "  void b() { held.field.publish(); }\n"
                                + "  void c() { held.ifThere(q -> q.publish()); }\n"
                                + "  void d() { specs.first().publish(); }\n"
                                + "  void e() { not.value().publish(); }\n"
                                + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        for (int line : new int[] {9, 10, 11, 12}) {
            assertTrue(spec.contains("Use.java:" + line + " "), line + ": " + spec);
            assertFalse(other.contains("Use.java:" + line + " "), other);
        }
        assertTrue(other.contains("Use.java:13 ") && !spec.contains("Use.java:13 "), other);
    }

    @Test
    void aSelfTypeKeepsTheTypeOfTheChain(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Node<S extends Node<S>> { S name() { return null; } }\n"
                            + "class Panel extends Node<Panel> { Panel pad() { return this; } }\n"
                            + "class Label extends Node<Label> { Label pad() { return this; } }\n"
                            + "class Use {\n"
                            + "  void a() { new Panel().name().pad(); }\n"
                            + "}");
        assertTrue(FlatRows.of(g.answer("used_by Panel.pad")).contains("Use.java:6"));
        assertFalse(FlatRows.of(g.answer("used_by Label.pad")).contains("Use.java:6"));
    }
}
