package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.Site;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Receiver typing rules, each on a small written source. */
class ReceiverTypingTest {

    @TempDir Path root;

    private void write(String... sources) throws Exception {
        int n = 0;
        for (String src : sources) {
            Files.writeString(root.resolve("F" + n + ".java"), "package p;\n" + src);
            n++;
        }
    }

    /** The target of each site of that name in line order: its display, or "-" when none. */
    private List<String> targets(String name, String... sources) throws Exception {
        write(sources);
        SourceIndex index = SourceIndex.build(root, 1);
        ReceiverTyping typing = new ReceiverTyping(index);
        List<Site> sites = new ArrayList<>(index.sites(name));
        sites.sort(Comparator.comparing((Site s) -> s.ctx.file.path).thenComparingInt(s -> s.line));
        List<String> out = new ArrayList<>();
        for (Site s : sites) {
            List<FMethod> c = typing.resolve(s).candidates();
            out.add(c.size() == 1 ? c.get(0).display() : "-");
        }
        return out;
    }

    /** Whether a site credits a method. */
    private interface Credit {
        boolean given(ReceiverTyping typing, Site site, FMethod target);
    }

    /** The lines of the sites of that name that credit the method of that owner. */
    private List<Integer> callersOf(String owner, String name, String... sources) throws Exception {
        write(sources);
        return lines(
                owner,
                name,
                (typing, site, target) ->
                        typing.resolve(site).candidates().stream()
                                .anyMatch(c ->
                                        typing.reaches(c, target)
                                                && typing.dispatchesTo(site, c, target)));
    }

    /** As {@link #callersOf}, but the site must also bind to the target among its overloads. */
    private List<Integer> boundTo(String owner, String name, String... sources) throws Exception {
        write(sources);
        return lines(owner, name, ReceiverTypingTest::binds);
    }

    private static boolean binds(ReceiverTyping typing, Site site, FMethod target) {
        return typing.resolve(site).candidates().stream()
                        .anyMatch(c -> typing.reaches(c, target) || typing.overloadOf(c, target))
                && typing.bindOverload(site, target, List.of(target)).binds();
    }

    private List<Integer> lines(String owner, String name, Credit credit) throws Exception {
        SourceIndex index = SourceIndex.build(root, 1);
        ReceiverTyping typing = new ReceiverTyping(index);
        FMethod target =
                index.methodsByName.get(name).stream()
                        .filter(m -> m.owner.simple.equals(owner))
                        .findFirst()
                        .orElseThrow();
        return index.sites(name).stream()
                .filter(s -> credit.given(typing, s, target))
                .map(s -> s.line)
                .sorted()
                .toList();
    }

    @Test
    void qualifiedSupertypeNamesItsOuterType() throws Exception {
        List<String> got =
                targets(
                        "run",
                        "class Other { interface Inner { void run(); } }",
                        "class Outer { interface Inner { void run(); } }",
                        "abstract class Impl implements Outer.Inner {}",
                        "class Use { void f(Impl i) { i.run(); } }");
        assertEquals(List.of("Outer.Inner.run()"), got);
    }

    @Test
    void aCallOnATypeThatDeclaresTheMethodCreditsOnlyThatDeclaration() throws Exception {
        String[] src = {
            "interface Api { void run(); }",
            "class Impl implements Api { public void run() {} }",
            "class Use {\n void f(Impl i, Api a) {\n i.run();\n a.run();\n }\n}"
        };
        assertEquals(List.of(5), callersOf("Api", "run", src));
    }

    @Test
    void anIntermediateOverrideCreditsOnlyTheNearestDeclaration() throws Exception {
        String[] src = {
            "class ShapeBase { void draw() {} }",
            "class ShapeMid extends ShapeBase {\n  void draw() { super.draw(); }\n}",
            "class ShapeLeaf extends ShapeMid {\n  void render() {\n    draw();\n  }\n}"
        };
        assertEquals(List.of(3), callersOf("ShapeBase", "draw", src));
        assertEquals(List.of(4), callersOf("ShapeMid", "draw", src));
    }

    @Test
    void aPrivateMethodIsNoOverride() throws Exception {
        String[] src = {
            "class Base {\n  private void help() {}\n  void b() {\n    help();\n  }\n}",
            "class Sub extends Base {\n  private void help() {}\n  void s() { help(); }\n}"
        };
        assertEquals(List.of(5), callersOf("Base", "help", src));
        assertEquals(List.of(4), callersOf("Sub", "help", src));
    }

    @Test
    void packagePrivateMethodsOverrideOnlyInOnePackage() throws Exception {
        Files.createDirectories(root.resolve("a"));
        Files.createDirectories(root.resolve("b"));
        Files.writeString(
                root.resolve("a/Base.java"),
                "package a;\npublic class Base {\n  void help() {}\n}");
        Files.writeString(
                root.resolve("b/Sub.java"),
                "package b;\npublic class Sub extends a.Base {\n  void help() {}\n}");
        SourceIndex index = SourceIndex.build(root, 2);
        FMethod base =
                index.methodsByName.get("help").stream()
                        .filter(m -> "Base".equals(m.owner.simple))
                        .findFirst()
                        .orElseThrow();
        FMethod sub =
                index.methodsByName.get("help").stream()
                        .filter(m -> "Sub".equals(m.owner.simple))
                        .findFirst()
                        .orElseThrow();
        assertFalse(sub.overrides(base));
    }

    @Test
    void anUntypedLambdaParameterResolvesToNothing() throws Exception {
        List<String> got =
                targets(
                        "key",
                        "class Msg { String key() { return \"\"; } }",
                        "class Bag { void"
                                + " each(java.util.function.Consumer<java.util.Map.Entry<String,"
                                + " String>> c) {} }",
                        "class Use { void f(Bag b) { b.each(e -> e.key()); } }");
        assertEquals(List.of("-"), got);
    }

    @Test
    void aLambdaParameterOverALibraryStreamResolvesToNothing() throws Exception {
        List<String> got =
                targets(
                        "key",
                        "class Msg { String key() { return \"\"; } }",
                        "class Use { void f(org.lib.Report r) {"
                                + " r.items().stream().takeWhile(e -> e.key() != null); } }");
        assertEquals(List.of("-"), got);
    }

    @Test
    void aVarFromAnUnknownExternalCallIsNoSourceReceiver() throws Exception {
        List<String> got =
                targets(
                        "uniqueMethod",
                        "class GuessOne { void uniqueMethod() {} }",
                        "class GuessUse {\n"
                                + " void viaVar() { var x = Missing.create(); x.uniqueMethod(); }\n"
                                + " void explicit() { Missing m = null; m.uniqueMethod(); }\n"
                                + " void chain() { Missing.create().uniqueMethod(); }\n"
                                + "}");
        assertEquals(List.of("-", "-", "-"), got);
    }

    @Test
    void aWildcardStaticImportResolvesItsOwnersFullName() throws Exception {
        Files.createDirectories(root.resolve("p1"));
        Files.createDirectories(root.resolve("p2"));
        Files.writeString(
                root.resolve("p1/Holder.java"),
                "package p1;\npublic class Holder {\n  public static void onlyHere() {}\n}");
        Files.writeString(
                root.resolve("p2/Holder.java"),
                "package p2;\npublic class Holder {\n  public static void other() {}\n}");
        Files.writeString(
                root.resolve("Use.java"),
                "package p;\nimport static p1.Holder.*;\nclass Use {\n"
                        + "  void go() { onlyHere(); }\n}");
        assertEquals(List.of(4), callersOf("Holder", "onlyHere"));
    }

    @Test
    void aTypeVariableParameterMatchesTheOverridingType() throws Exception {
        String[] src = {
            "class Foo {}",
            "interface Handler<T> { void handle(T t); }",
            "class H implements Handler<Foo> { public void handle(Foo f) {} }",
            "class Use {\n void f(Handler<Foo> h, Foo x) {\n h.handle(x);\n }\n}"
        };
        assertEquals(List.of(4), callersOf("H", "handle", src));
    }

    @Test
    void aBoundedTypeVariableIsTypedAsItsBound() throws Exception {
        List<String> got =
                targets(
                        "id",
                        "interface HasId { int id(); }",
                        "class Other { int id() { return 1; } }",
                        "class Svc<E extends HasId> {\n"
                                + " E held;\n"
                                + " void f(E e) { e.id(); held.id(); }\n"
                                + "}");
        assertEquals(List.of("HasId.id()", "HasId.id()"), got);
    }

    @Test
    void anIntersectionTypeVariableIsTypedAsEveryBound() throws Exception {
        String[] src = {
            "interface HasId { int id(); }",
            "interface HasName { String name(); }",
            "class Svc {\n"
                    + "  <T extends HasId & HasName> String label(T t) {\n"
                    + "    return t.id() + t.name();\n"
                    + "  }\n"
                    + "}"
        };
        assertEquals(List.of("HasId.id()"), targets("id", src));
        assertEquals(List.of("HasName.name()"), targets("name", src));
    }

    @Test
    void anOverloadOfTheReceiversAncestryCompetesWithTheTarget() throws Exception {
        String[] src = {
            "class Base { void put(String s) {} }",
            "class Sub extends Base { void put(Integer i) {} }",
            "class Use {\n void f(Sub x, Integer n, String str) {\n x.put(n);\n x.put(str);\n }\n}"
        };
        assertEquals(List.of(5), boundTo("Base", "put", src));
    }

    @Test
    void anOverriddenGenericDeclarationIsNoOverload() throws Exception {
        String[] src = {
            "class Foo {}",
            "abstract class Base<E> { abstract void handle(E e); }",
            "class H extends Base<Foo> { void handle(Foo f) {} }",
            "interface Sink<E> { void put(E e); }",
            "class S implements Sink<Foo> {\n public void put(Foo f) {}\n void put(String s) {}\n}",
            "class Use {\n void f(H h, S s, Foo x) {\n h.handle(x);\n s.put(x);\n }\n}"
        };
        assertEquals(List.of(4), boundTo("H", "handle", src));
        assertEquals(List.of(5), boundTo("S", "put", src));
    }

    @Test
    void theOverloadOfTheArgumentsOwnTypeWins() throws Exception {
        String object = " void save(Object o) {}\n";
        String string = " void save(String s) {}\n";
        String lit = " void lit() {\n save(\"s\");\n }\n}";
        assertEquals(List.of(), boundTo("Ov", "save", "class Ov {\n" + object + string + lit));
        assertEquals(List.of(6), boundTo("Ov", "save", "class Ov {\n" + string + object + lit));
        assertEquals(
                List.of("Ov.save(String)"),
                targets("save", "class Ov {\n" + object + string + lit));
    }

    @Test
    void aQualifiedSuperCallsTheNamedSupertype() throws Exception {
        List<String> got =
                targets(
                        "greet",
                        "interface Greeter { default void greet() {} }",
                        "class Loud implements Greeter {\n public void greet() {\n"
                                + " Greeter.super.greet();\n }\n}",
                        "class Base { void greet() {} }",
                        "class Outer extends Base {\n void greet() {}\n class In {\n"
                                + " void f() { Outer.super.greet(); }\n }\n}");
        assertEquals(List.of("Greeter.greet()", "Base.greet()"), got);
    }

    @Test
    void aQualifiedThisCallsTheEnclosingType() throws Exception {
        List<String> got =
                targets(
                        "doWork",
                        "class InnerBase { void doWork() {} }",
                        "class OuterBox {\n"
                                + " void doWork() {}\n"
                                + " class Inner extends InnerBase {\n"
                                + "  void f() { OuterBox.this.doWork(); }\n"
                                + " }\n"
                                + "}");
        assertEquals(List.of("OuterBox.doWork()"), got);
    }

    @Test
    void aVarTypedAsAnAnonymousClassKeepsItsOwnMethods() throws Exception {
        List<String> got =
                targets(
                        "extra",
                        "class Beta { void onlyBeta() {} }",
                        "class Box<T> {\n"
                                + " T get() { return null; }\n"
                                + " void use() {\n"
                                + "  var b2 = new Box<Beta>(new Beta()) {\n"
                                + "   void extra() { get().onlyBeta(); }\n"
                                + "  };\n"
                                + "  b2.extra();\n"
                                + " }\n"
                                + "}");
        assertEquals(List.of("Box.<anon@5>.extra()"), got);
    }

    @Test
    void anElementOfAnArrayIsTypedAsItsElementType() throws Exception {
        List<String> got =
                targets(
                        "key",
                        "class Msg { String key() { return \"\"; } }",
                        "class Other { String key() { return \"\"; } }",
                        "class Use {\n"
                                + " void f(Msg[] a, Msg[][] b) {\n"
                                + " a[0].key();\n"
                                + " b[0][1].key();\n"
                                + " }\n"
                                + "}");
        assertEquals(List.of("Msg.key()", "Msg.key()"), got);
    }

    @Test
    void anEnumConstantReceiverIsTypedAsItsEnum() throws Exception {
        List<String> got =
                targets(
                        "label",
                        "enum Status {\n OPEN;\n String label() { return \"\"; }\n}",
                        "class Use { String f() { return Status.OPEN.label(); } }");
        assertEquals(List.of("Status.label()"), got);
    }

    @Test
    void aJdkGenericResultCarriesItsElementType() throws Exception {
        List<String> got =
                targets(
                        "ship",
                        "class Order { void ship() {} }",
                        "class Source { Order get() { return null; } }",
                        "class Use {\n"
                            + " void f(java.util.Map<String, Order> m, java.util.Optional<Order> o,"
                            + " Source s) {\n"
                            + "  m.get(\"x\").ship();\n"
                            + "  o.orElseThrow().ship();\n"
                            + "  var order = Objects.requireNonNull(s.get());\n"
                            + "  order.ship();\n"
                            + " }\n"
                            + "}");
        assertEquals(List.of("Order.ship()", "Order.ship()", "Order.ship()"), got);
    }

    @Test
    void aStreamChainKeepsItsElementTypeThroughFilter() throws Exception {
        List<String> got =
                targets(
                        "ship",
                        "class Order { void ship() {} }",
                        "class Use {\n void f(java.util.Collection<Order> orders) {\n"
                                + "  orders.stream()\n"
                                + "      .filter(o -> o != null)\n"
                                + "      .filter(o -> { o.ship(); return true; });\n"
                                + " }\n}");
        assertEquals(List.of("Order.ship()"), got);
    }

    @Test
    void aLombokGetterKeepsItsFieldTypeArguments() throws Exception {
        List<String> got =
                targets(
                        "ship",
                        "class Order { void ship() {} }",
                        "@lombok.Data class Customer { java.util.List<Order> orders; }",
                        "class Use {\n"
                            + " void f(Customer c) {\n"
                            + "  c.getOrders().stream().filter(o -> { o.ship(); return true; });\n"
                            + " }\n"
                            + "}");
        assertEquals(List.of("Order.ship()"), got);
    }

    @Test
    void aTypeVariableIsReadFromTheArgumentsOfTheCall() throws Exception {
        List<String> got =
                targets(
                        "ship",
                        "class Order { void ship() {} }",
                        "class Decoy { void ship() {} }",
                        "interface Work<R> { R run() throws Exception; }",
                        "class Source { Order get() { return null; } }",
                        "class Use {\n"
                            + " <T> T in(int site, java.util.function.Supplier<T> work) { return"
                            + " work.get(); }\n"
                            + " <T> T as(Work<T> work) { return null; }\n"
                            + " <T> java.util.List<T> all(Class<T> type) { return null; }\n"
                            + " void f(Source s) {\n"
                            + "  in(1, () -> s.get()).ship();\n"
                            + "  in(1, s::get).ship();\n"
                            + "  as(() -> { return s.get(); }).ship();\n"
                            + "  all(Order.class).getFirst().ship();\n"
                            + "  ArgumentCaptor.forClass(Order.class).getValue().ship();\n"
                            + " }\n"
                            + "}");
        assertEquals(Collections.nCopies(5, "Order.ship()"), got);
    }

    @Test
    void anInheritedNestedTypeIsFoundThroughTheInheritingType() throws Exception {
        List<String> got =
                targets(
                        "ship",
                        "interface Plans { class Target { void ship() {} } }",
                        "class Service implements Plans {}",
                        "class Decoy { void ship() {} }",
                        "class Use { void f(Service.Target t) { t.ship(); } }");
        assertEquals(List.of("Plans.Target.ship()"), got);
    }

    @Test
    void aGuessByNameFitsTheNumberOfArguments() throws Exception {
        List<String> got =
                targets(
                        "ship",
                        "class Order { void ship(int a, int b) {} }",
                        "class Use { java.util.function.Consumer<?> f() { return box ->"
                                + " box.ship(1); } }");
        assertEquals(List.of("-"), got);
    }

    @Test
    void aTypeVariableNamedLikeItsQualifiedBoundTakesTheBound() throws Exception {
        assertEquals(
                List.of("Other.Builder.build()"),
                targets(
                        "build",
                        "class Other { static class Builder { void build() {} } }",
                        "class Holder<Builder extends Other.Builder> {\n"
                                + " void f(Builder b) { b.build(); }\n}"));
    }

    @Test
    void boundsThatLeadBackToTheirVariableNameNoType() throws Exception {
        assertEquals(
                List.of("-"),
                targets(
                        "build",
                        "class Other { void build() {} }",
                        "class Another { void build() {} }",
                        "class Holder<A extends B, B extends A> {\n"
                                + " void f(A a) { a.build(); }\n"
                                + "}"));
    }

    @Test
    void aLoopVariableIsNotInScopeInWhatItGoesOver() throws Exception {
        assertEquals(
                List.of("Kid.ping()"),
                targets(
                        "ping",
                        "class Kid { void ping() {} }",
                        "class Other { void ping() {} }",
                        "class Use {\n java.util.List<Kid> kids;\n"
                                + " void f() { for (var kids : kids) kids.ping(); }\n}"));
    }

    @Test
    void aDefaultOrPrivateMethodLeavesAnInterfaceFunctional() throws Exception {
        List<String> got =
                targets(
                        "ship",
                        "class Order { void ship() {} }",
                        "class Decoy { void ship() {} }",
                        "interface Each { void on(Order o); default void other() {}"
                                + " private void hidden() {} }",
                        "interface Make<R> { R make(); default void other() {} }",
                        "class Bag { void each(Each e) {} <R> R call(Make<R> m) { return null; } }",
                        "class Use {\n void f(Bag b) {\n b.each(t -> t.ship());\n"
                                + " b.call(() -> new Order()).ship();\n }\n}");
        assertEquals(List.of("Order.ship()", "Order.ship()"), got);
    }

    @Test
    void aTypeVariableWithoutABoundIsNoClassOfItsName() throws Exception {
        List<String> got =
                targets(
                        "ping",
                        "class Thing { void ping() {} }",
                        "class Other { void ping() {} }",
                        "interface Each<Thing> { void on(Thing t); }",
                        "class Use {\n <Thing> void go(Thing x) { x.ping(); }\n"
                                + " <Thing> Thing made() { return null; }\n"
                                + " void f(Each<?> e) { take(t -> t.ping()); made().ping(); }\n"
                                + " void take(Each<?> e) {}\n}");
        assertEquals(List.of("-", "-", "-"), got);
    }

    @Test
    void aGenericInnerClassInheritsItsOuterTypeArguments() throws Exception {
        List<String> got =
                targets(
                        "touch",
                        "class Item { void touch() {} }",
                        "class Outer<T> {\n"
                                + " T value;\n"
                                + " class Inner { T get() { return value; } }\n"
                                + "}",
                        "class Use {\n Outer<Item> o;\n void f() {\n"
                                + "  Outer<Item>.Inner i = o.new Inner();\n"
                                + "  i.get().touch();\n"
                                + "  o.new Inner().get().touch();\n"
                                + " }\n}");
        assertEquals(List.of("Item.touch()", "Item.touch()"), got);
    }

    @Test
    void aVarargsParameterKeepsItsSignature() throws Exception {
        assertEquals(
                List.of("Var.a(String)", "Var.a(String...)"),
                targets(
                        "a",
                        "class Var {\n"
                                + " static void a(String s) {}\n"
                                + " static void a(String... s) {}\n"
                                + " void call() {\n"
                                + "  a(\"x\");\n"
                                + "  a(\"x\", \"y\");\n"
                                + " }\n"
                                + "}"));
    }

    @Test
    void aRepositoryFragmentImplementationTakesTheRepositoryCallers() throws Exception {
        String[] src = {
            "import org.springframework.data.jpa.repository.JpaRepository;\n"
                    + "interface ProductRepository extends JpaRepository<Product, Long>,"
                    + " ProductRepositoryCustom {}",
            "interface ProductRepositoryCustom {\n"
                    + "  void searchByCategoryAndName(String c, String n);\n"
                    + "  void countInCategory(String c);\n"
                    + "}",
            "class ProductRepositoryImpl implements ProductRepositoryCustom {\n"
                    + "  public void searchByCategoryAndName(String c, String n) {}\n"
                    + "  public void countInCategory(String c) {}\n"
                    + "}",
            "class Product {}",
            "import org.springframework.data.jpa.repository.JpaRepository;\n"
                    + "interface OrderRepository extends JpaRepository<Product, Long>,"
                    + " OrderRepositoryCustom {}",
            "interface OrderRepositoryCustom { void search(String q); }",
            "class OrderRepositoryCustomImpl implements OrderRepositoryCustom {\n"
                    + "  public void search(String q) {}\n"
                    + "}",
            "class ProductService {\n"
                    + "  ProductRepository repository;\n"
                    + "  OrderRepository orders;\n"
                    + "  void search(String c, String n) {\n"
                    + "    repository.searchByCategoryAndName(c, n);\n"
                    + "    orders.search(n);\n"
                    + "  }\n"
                    + "}"
        };
        assertEquals(
                List.of(6), callersOf("ProductRepositoryImpl", "searchByCategoryAndName", src));
        assertEquals(List.of(7), callersOf("OrderRepositoryCustomImpl", "search", src));
    }

    @Test
    void everyDimensionOfAParameterTellsOverloadsApart() throws Exception {
        write(
                "record Grid(int[][] cells) { Grid {} }",
                "class Box {\n void put(String[] a) {}\n void put(String[][] a) {}\n"
                        + " void add(String[]... a) {}\n}");
        SourceIndex index = SourceIndex.build(root, 1);
        List<String> got =
                Stream.of("put", "add", "<init>")
                        .flatMap(n -> index.methodsByName.get(n).stream())
                        .filter(m -> !"Box.<init>".equals(m.owner.simple + "." + m.name))
                        .map(FMethod::display)
                        .sorted()
                        .toList();
        assertEquals(
                List.of(
                        "Box.add(String[]...)",
                        "Box.put(String[])",
                        "Box.put(String[][])",
                        "Grid.<init>(int[][])"),
                got);
    }
}
