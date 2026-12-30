package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** {@code calls}: every kind of target (route, request, type, method, member) and the misses. */
class CallsTargetsTest {

    private static Grammar project(Path root) throws Exception {
        shop(root);
        sameNames(root);
        shapes(root);
        plainTypes(root);
        for (String n : new String[] {"Widget", "WidgetA", "WidgetB", "WidgetC", "Gadget"}) {
            Fixtures.write(root, "src/main/java/w/" + n + ".java", "package w; class " + n + " {}");
        }
        return new Grammar(SourceIndex.build(root, 2));
    }

    /** A route, a router function, and a web call of the route. */
    private static void shop(Path root) throws Exception {
        Fixtures.write(root, "pom.xml", "<project><artifactId>spring-boot</artifactId></project>");
        Fixtures.write(
                root,
                "src/main/java/shop/Ctl.java",
                "package shop;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController @RequestMapping(\"/api\") public class Ctl {\n"
                        + "  Svc svc;\n"
                        + "  @GetMapping(\"/x\") public String x() { svc.run(); return \"\"; }\n"
                        + "  @GetMapping(\"/y\") public String y() { return \"\"; }\n"
                        + "}\n");
        Fixtures.write(
                root,
                "src/main/java/shop/Svc.java",
                "package shop; public class Svc { Repo repo; void run() { repo.save(); } }");
        Fixtures.write(
                root,
                "src/main/java/shop/Repo.java",
                "package shop; public class Repo { void save() {} }");
        Fixtures.write(
                root,
                "src/main/java/shop/Fn.java",
                "package shop;\n@Component\npublic class Fn {\n"
                        + "  Svc svc;\n"
                        + "  RouterFunction<ServerResponse> r() {\n"
                        + "    return RouterFunctions.route()\n"
                        + "        .POST(\"/lam\", request -> { svc.run(); return null; })\n"
                        + "        .build();\n"
                        + "  }\n}");
        Fixtures.write(
                root,
                "web/package.json",
                "{ \"name\": \"w\", \"dependencies\": { \"react\": \"18.0.0\" } }");
        Fixtures.write(
                root,
                "web/src/api.ts",
                "export async function load() {\n  await fetch('/api/x');\n}\n");
    }

    /** Types of one simple name in two packages. */
    private static void sameNames(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/a/Dup.java",
                "package a; class Dup { Pa pa; void one() { pa.go(); } }");
        Fixtures.write(
                root,
                "src/main/java/b/Dup.java",
                "package b; class Dup { Pb pb; void two() { pb.stop(); } }");
        Fixtures.write(root, "src/main/java/a/Pa.java", "package a; class Pa { void go() {} }");
        Fixtures.write(root, "src/main/java/b/Pb.java", "package b; class Pb { void stop() {} }");
        Fixtures.write(
                root,
                "src/main/java/i1/Twin.java",
                "package i1; public interface Twin { void area(); }");
        Fixtures.write(
                root,
                "src/main/java/i2/Twin.java",
                "package i2; public interface Twin { void area(); }");
        Fixtures.write(
                root,
                "src/main/java/p/Both.java",
                "package p; class Both implements i1.Twin, i2.Twin { public void area() {} }");
    }

    private static void shapes(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Shape.java",
                "package p; interface Shape { void area(); void name(); }");
        Fixtures.write(
                root,
                "src/main/java/p/Circle.java",
                "package p; class Circle implements Shape { public void area() {} public void"
                        + " name() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Square.java",
                "package p; class Square implements Shape { public void area() {} public void"
                        + " name() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/User.java",
                "package p; class User { Shape s; void draw() { s.area(); } }");
    }

    /** An enum, a type without methods, overloads, and two methods that call each other. */
    private static void plainTypes(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Color.java",
                "package p; enum Color { RED, GREEN; int code; void paint() {} }");
        Fixtures.write(root, "src/main/java/p/Bare.java", "package p; class Bare { int n; }");
        Fixtures.write(
                root,
                "src/main/java/p/Ov.java",
                "package p; class Ov { Pa2 q; void f(int i) { q.one(); } void f(String s) {"
                        + " q.two(); } }");
        Fixtures.write(
                root,
                "src/main/java/p/Pa2.java",
                "package p; class Pa2 { void one() {} void two() {} }");
        Fixtures.write(
                root,
                "src/main/java/p/Ping.java",
                "package p; class Ping { Pong o; void ping() { o.pong(); } }");
        Fixtures.write(
                root,
                "src/main/java/p/Pong.java",
                "package p; class Pong { Ping o; void pong() { o.ping(); } }");
    }

    @Test
    void routeListsItsHandlerAndWhatTheHandlerCalls(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls GET /api/x");
        assertTrue(out.contains("target  Ctl.x"), out);
        assertTrue(out.contains("Svc.run()"), out);
        assertTrue(out.contains("Repo.save()") && out.contains("depth 2"), out);
    }

    @Test
    void routeWhoseHandlerHasNoBodyCallsNothing(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls GET /api/y");
        assertTrue(out.contains("calls (0)"), out);
    }

    @Test
    void routeWithoutAHandlerMethodCallsNothing(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls POST /lam");
        assertFalse(out.contains("Not found"), out);
        assertTrue(out.contains("lambda in Fn.r") && out.contains("calls (0)"), out);
    }

    @Test
    void usedByRouteWithoutAHandlerMethodIsNotNotFound(@TempDir Path root) throws Exception {
        String out = project(root).answer("used_by POST /lam");
        assertFalse(out.contains("Not found"), out);
        assertTrue(out.contains("lambda in Fn.r") && out.contains("used_by (0)"), out);
    }

    @Test
    void unknownRouteIsNotFound(@TempDir Path root) throws Exception {
        assertEquals("Not found: GET /nope", project(root).answer("calls GET /nope"));
    }

    @Test
    void requestSiteJoinHopDoesNotCountTowardDepth(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String out = g.answer("calls GET /api/x depth 1");
        assertTrue(out.contains("Ctl.x"), out);
        assertTrue(out.contains("Svc.run()"), out);
        assertFalse(out.contains("Repo.save"), out);
        assertEquals(out, g.answer("calls GET /api/x depth 1"));
    }

    @Test
    void typeWithMethodsListsWhatTheyCall(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Svc");
        assertTrue(out.contains("target  shop.Svc"), out);
        assertTrue(out.contains("Repo.save()"), out);
    }

    @Test
    void typeWithoutMethodsListsOnlyItself(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Bare");
        assertTrue(out.startsWith("target  p.Bare"), out);
        assertFalse(out.contains("calls ("), out);
    }

    @Test
    void twoTypesWithTheSameSimpleNameBothAreWalked(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Dup");
        assertTrue(out.contains("target  a.Dup") && out.contains("target  b.Dup"), out);
        assertTrue(out.contains("Pa.go()") && out.contains("Pb.stop()"), out);
        assertTrue(out.contains("calls (2)"), out);
    }

    @Test
    void methodListsItsCalleesWithoutAnUnneededTarget(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls User.draw");
        assertFalse(out.contains("target"), out);
        assertTrue(out.contains("Shape.area()"), out);
    }

    @Test
    void overloadedNameWalksEveryOverload(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String all = g.answer("calls Ov.f");
        assertTrue(all.contains("Pa2.one()") && all.contains("Pa2.two()"), all);
        assertTrue(all.contains("target"), all);
        String one = g.answer("calls Ov.f(int)");
        assertTrue(one.contains("Pa2.one()"), one);
        assertFalse(one.contains("Pa2.two()"), one);
    }

    @Test
    void interfaceMethodListsItsImplementationsAsRows(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Shape.area");
        assertTrue(out.contains("Circle.area()") && out.contains("Square.area()"), out);
        assertFalse(out.contains("name()"), out);
        assertTrue(out.contains("calls (2)"), out);
    }

    @Test
    void interfaceTypeListsImplementationsOfAllItsMethods(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Shape");
        assertTrue(out.contains("Circle.area()") && out.contains("Square.name()"), out);
        assertTrue(out.contains("calls (4)"), out);
    }

    @Test
    void enumConstantAndFieldAreOnlyTargets(@TempDir Path root) throws Exception {
        Grammar g = project(root);
        String constant = g.answer("calls Color.RED");
        assertTrue(
                constant.contains("target  Color.RED") && constant.contains("calls (0)"), constant);
        String field = g.answer("calls Color.code");
        assertTrue(field.contains("target  Color.code") && field.contains("calls (0)"), field);
    }

    @Test
    void notFoundWithoutCloseNames(@TempDir Path root) throws Exception {
        assertEquals("Not found: Nothing", project(root).answer("calls Nothing"));
    }

    @Test
    void notFoundSuggestsNamesWithSmallEditDistance(@TempDir Path root) throws Exception {
        assertEquals(
                "Not found: adget\n"
                        + "did you mean  src/main/java/w/Gadget.java:1  Gadget\n"
                        + "did you mean  src/main/java/w/Widget.java:1  Widget",
                project(root).answer("calls adget"));
    }

    @Test
    void notFoundSuggestsAtMostFiveNames(@TempDir Path root) throws Exception {
        assertEquals(
                "Not found: idget\n"
                        + "did you mean  src/main/java/w/Widget.java:1  Widget\n"
                        + "did you mean  src/main/java/w/Gadget.java:1  Gadget\n"
                        + "did you mean  src/main/java/w/WidgetA.java:1  WidgetA\n"
                        + "did you mean  src/main/java/w/WidgetB.java:1  WidgetB\n"
                        + "did you mean  src/main/java/w/WidgetC.java:1  WidgetC",
                project(root).answer("calls idget"));
    }

    @Test
    void notFoundWithAShortNameHasNoCloseNames(@TempDir Path root) throws Exception {
        assertEquals("Not found: id", project(root).answer("calls id"));
    }

    @Test
    void aCycleOfCallsIsWalkedOnce(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Ping.ping");
        assertTrue(out.contains("Pong.pong()") && out.contains("Ping.ping()"), out);
        assertTrue(out.contains("calls (2)"), out);
    }

    @Test
    void anInterfaceOwnOverloadIsNotAnImplementation(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Gen.java",
                "package p; interface Gen { <T> void m(T t); void m(String s); }");
        Fixtures.write(
                root,
                "src/main/java/p/Impl.java",
                "package p; class Impl implements Gen {"
                        + " public <T> void m(T t) {} public void m(String s) {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Gen.m(String)");
        assertTrue(out.contains("Impl.m(String)"), out);
        assertFalse(out.contains("Gen.m(T)"), out);
    }

    @Test
    void anImplementationOfTwoInterfacesIsListedOnce(@TempDir Path root) throws Exception {
        String out = project(root).answer("calls Twin");
        assertEquals(1, out.split("Both.area\\(\\)", -1).length - 1, out);
    }

    private static void workers(Path root) throws Exception {
        Fixtures.write(
                root,
                "p/BaseWorker.java",
                "package p;\n"
                        + "public abstract class BaseWorker<T> {\n"
                        + "  public void work() { prepare(); execute(); }\n"
                        + "  protected abstract void prepare();\n"
                        + "  protected abstract void execute();\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/OrderWorker.java",
                "package p;\n"
                        + "import org.springframework.stereotype.Service;\n"
                        + "@Service\n"
                        + "public class OrderWorker extends BaseWorker<String> {\n"
                        + "  @Override protected void prepare() { audit(); }\n"
                        + "  @Override protected void execute() { save(); }\n"
                        + "  void audit() {}\n"
                        + "  void save() {}\n"
                        + "}\n");
        Fixtures.write(
                root,
                "p/Ctl.java",
                "package p;\n"
                        + "import org.springframework.web.bind.annotation.*;\n"
                        + "@RestController class Ctl {\n"
                        + "  private final OrderWorker w;\n"
                        + "  Ctl(OrderWorker w) { this.w = w; }\n"
                        + "  @GetMapping(\"/go\") void go() { w.work(); }\n"
                        + "}\n");
    }

    @Test
    void anAbstractClassMethodListsItsImplementationsAndCallsWalkIntoThem(@TempDir Path root)
            throws Exception {
        workers(root);
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String base = g.answer("calls BaseWorker.prepare");
        assertTrue(base.contains("OrderWorker.prepare()"), base);
        assertTrue(base.contains("OrderWorker.audit()"), base);
        String work = g.answer("calls OrderWorker.work");
        assertTrue(work.contains("OrderWorker.prepare()"), work);
        assertTrue(work.contains("OrderWorker.execute()"), work);
        assertTrue(work.contains("OrderWorker.audit()"), work);
        assertTrue(work.contains("OrderWorker.save()"), work);
        String route = g.answer("calls GET /go");
        assertTrue(route.contains("OrderWorker.prepare()"), route);
        assertTrue(route.contains("OrderWorker.audit()"), route);
    }

    @Test
    void anOverriddenMethodWithABodyIsListedAndWalkedInto(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                "package p; class Base { void run() { step(); } void step() { baseOnly(); } void"
                        + " baseOnly() {} }");
        Fixtures.write(
                root,
                "p/Sub.java",
                "package p; class Sub extends Base { @Override void step() { subOnly(); } void"
                        + " subOnly() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Base.run");
        assertTrue(out.contains("Base.step()") && out.contains("Base.baseOnly()"), out);
        assertTrue(out.contains("Sub.step()") && out.contains("Sub.subOnly()"), out);
    }

    @Test
    void anExactReceiverDoesNotWalkIntoFurtherOverrides(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "p/Base.java",
                "package p; class Base { void step() { baseOnly(); } void baseOnly() {} }");
        Fixtures.write(
                root,
                "p/Sub.java",
                "package p; class Sub extends Base { void step() { subOnly(); } void subOnly() {}"
                        + " }");
        Fixtures.write(
                root,
                "p/Leaf.java",
                "package p; class Leaf extends Sub { void step() { leafOnly(); } void leafOnly()"
                        + " {} }");
        Fixtures.write(
                root,
                "p/Caller.java",
                "package p; class Caller { void go() { new Sub().step(); } }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Caller.go depth 3");
        assertTrue(out.contains("Sub.step()") && out.contains("subOnly()"), out);
        assertFalse(out.contains("Leaf.step") || out.contains("leafOnly"), out);
    }

    @Test
    void aConcreteMethodCallWalksIntoSubclassOverrides(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/BaseService.java",
                "package p; abstract class BaseService {\n"
                        + "  public String run() { return step(); }\n"
                        + "  protected String step() { return \"base\"; }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/main/java/p/CustomService.java",
                "package p; class CustomService extends BaseService {\n"
                        + "  @Override protected String step() { return customHelper(); }\n"
                        + "  String customHelper() { return \"custom\"; }\n"
                        + "}");
        Fixtures.write(
                root,
                "src/main/java/p/AbsCaller.java",
                "package p; class AbsCaller {\n"
                        + "  BaseService service;\n"
                        + "  void go() { service.run(); }\n"
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls AbsCaller.go depth 3");
        assertTrue(out.contains("BaseService.step()"), out);
        assertTrue(out.contains("CustomService.step()"), out);
        assertTrue(out.contains("customHelper()"), out);
    }

    @Test
    void enumConstantBodiesAreImplementationsOfTheirInterface(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "p/Calc.java", "package p; interface Calc { int apply(int a, int b); }");
        Fixtures.write(
                root,
                "p/Op.java",
                "package p;\n"
                        + "enum Op implements Calc {\n"
                        + "  ADD { public int apply(int a, int b) { return a + b; } },\n"
                        + "  MUL { public int apply(int a, int b) { return a * b; } }\n"
                        + "}\n");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Calc.apply");
        assertTrue(out.contains("Op.<anon@3>.apply"), out);
        assertTrue(out.contains("Op.<anon@4>.apply"), out);
    }

    @Test
    void aDefaultMethodStillListsTheMethodsThatOverrideIt(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Rule.java",
                "package p; interface Rule { default void check() { note(); } void note(); }");
        Fixtures.write(
                root,
                "src/main/java/p/Strict.java",
                "package p; class Strict implements Rule { public void check() {} public void"
                        + " note() {} }");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Rule.check");
        assertTrue(out.contains("Strict.check()"), out);
        assertTrue(out.contains("Rule.note()"), out);
    }

    @Test
    void aDefaultMethodCallWalksIntoItsOverridesAndTheirBody(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Task.java",
                "package p; interface Task { default void runTwice() { execute(); } void execute();"
                        + " }");
        Fixtures.write(
                root,
                "src/main/java/p/DirectTask.java",
                "package p; class DirectTask implements Task {\n"
                        + "  public void runTwice() { directTwiceHelper(); }\n"
                        + "  public void execute() {}\n"
                        + "  void directTwiceHelper() {}\n"
                        + "}");
        Fixtures.write(
                root,
                "src/main/java/p/Runner.java",
                "package p; class Runner { void runDefault(Task t) { t.runTwice(); } }");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String task = g.answer("calls Task.runTwice depth 3");
        assertTrue(task.contains("DirectTask.runTwice()"), task);
        assertTrue(task.contains("directTwiceHelper()"), task);
        String runner = g.answer("calls Runner.runDefault depth 3");
        assertTrue(runner.contains("DirectTask.runTwice()"), runner);
        assertTrue(runner.contains("directTwiceHelper()"), runner);
    }

    @Test
    void genericReceiverTypeArgumentsPickTheImplementation(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/EventHandler.java",
                "package p; interface EventHandler<T> { void handle(T event); }");
        Fixtures.write(root, "src/main/java/p/OrderEvent.java", "package p; class OrderEvent {}");
        Fixtures.write(root, "src/main/java/p/AuditEvent.java", "package p; class AuditEvent {}");
        Fixtures.write(
                root,
                "src/main/java/p/OrderEventHandler.java",
                "package p; class OrderEventHandler implements EventHandler<OrderEvent> {\n"
                        + "  public void handle(OrderEvent event) { orderDone(); }\n"
                        + "  void orderDone() {}\n"
                        + "}");
        Fixtures.write(
                root,
                "src/main/java/p/AuditEventHandler.java",
                "package p; class AuditEventHandler implements EventHandler<AuditEvent> {\n"
                        + "  public void handle(AuditEvent event) { auditDone(); }\n"
                        + "  void auditDone() {}\n"
                        + "}");
        Fixtures.write(
                root,
                "src/main/java/p/OrderService.java",
                "package p; class OrderService {\n"
                        + "  EventHandler<OrderEvent> handler;\n"
                        + "  void pay(OrderEvent event) { handler.handle(event); }\n"
                        + "}");
        Grammar g = new Grammar(SourceIndex.build(root, 2));
        String out = g.answer("calls OrderService.pay depth 3");
        assertTrue(out.contains("OrderEventHandler.handle(OrderEvent)"), out);
        assertTrue(out.contains("orderDone()"), out);
        assertFalse(out.contains("AuditEventHandler"), out);
        String audit = g.answer("used_by AuditEventHandler.handle(AuditEvent)");
        assertFalse(audit.contains("OrderService.pay"), audit);
    }

    /** A command handler interface and what each of these files declares beside it. */
    private static Grammar commands(Path root, String... sources) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Handler.java",
                "package p; interface Handler<C, R> { R handle(C command); }");
        for (int i = 0; i < sources.length; i++) {
            Fixtures.write(root, "src/main/java/p/F" + i + ".java", "package p; " + sources[i]);
        }
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void aLibraryTypeArgumentIsNoTypeOfTheProject(@TempDir Path root) throws Exception {
        Grammar g =
                commands(
                        root,
                        "record CreateItem(String name) {}",
                        "record ItemId(String id) {}",
                        "class CreateHandler implements Handler<CreateItem, ItemId> {"
                                + " public ItemId handle(CreateItem c) { return null; } }",
                        "class DeleteHandler implements Handler<String, Boolean> {"
                                + " public Boolean handle(String c) { return true; } }",
                        "class BatchHandler implements Handler<String[], Boolean> {"
                                + " public Boolean handle(String[] c) { return true; } }",
                        "class Creates { Handler<CreateItem, ItemId> handler;"
                                + " void create(CreateItem c) { handler.handle(c); } }",
                        "class Deletes { Handler<String, Boolean> handler;"
                                + " void delete(String id) { handler.handle(id); } }");
        String create = g.answer("calls Creates.create depth 3");
        assertTrue(create.contains("CreateHandler.handle"), create);
        assertFalse(create.contains("DeleteHandler"), create);
        assertFalse(create.contains("BatchHandler"), create);
        String delete = g.answer("calls Deletes.delete depth 3");
        assertTrue(delete.contains("DeleteHandler.handle"), delete);
        assertFalse(delete.contains("CreateHandler"), delete);
        String creates = g.answer("used_by CreateHandler.handle");
        assertTrue(creates.contains("Creates.create"), creates);
        assertFalse(creates.contains("Deletes.delete"), creates);
        String deletes = g.answer("used_by DeleteHandler.handle");
        assertTrue(deletes.contains("Deletes.delete"), deletes);
        assertFalse(deletes.contains("Creates.create"), deletes);
    }

    @Test
    void aLibraryTypeArgumentAboveTheProjectTypeMayStandForIt(@TempDir Path root) throws Exception {
        Grammar g =
                commands(
                        root,
                        "class Money implements Comparable<Money> {"
                                + " public int compareTo(Money m) { return 0; } }",
                        "class Remote extends lib.Command {}",
                        "class MoneyHandler implements Handler<Money, Money> {"
                                + " public Money handle(Money c) { return c; } }",
                        "class RemoteHandler implements Handler<Remote, Remote> {"
                                + " public Remote handle(Remote c) { return c; } }",
                        "class AnyHandler implements Handler<Object, Money> {"
                                + " public Money handle(Object c) { return null; } }",
                        "class Use {\n"
                                + "  Handler<? extends Comparable, ?> compared;\n"
                                + "  Handler<? extends lib.Command, ?> remote;\n"
                                + "  Handler<? super Money, Money> any;\n"
                                + "  void compare() { compared.handle(null); }\n"
                                + "  void send() { remote.handle(null); }\n"
                                + "  void take(Money m) { any.handle(m); }\n"
                                + "}");
        String money = g.answer("used_by MoneyHandler.handle");
        assertTrue(money.contains("Use.compare"), money);
        String remote = g.answer("used_by RemoteHandler.handle");
        assertTrue(remote.contains("Use.send"), remote);
        String any = g.answer("used_by AnyHandler.handle");
        assertTrue(any.contains("Use.take"), any);
        assertTrue(g.answer("calls Use.take").contains("AnyHandler.handle"), any);
    }

    @Test
    void theImplementationsStandBeforeWhatTheyCall(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "src/main/java/p/Step.java", "package p; interface Step { void run(); }");
        StringBuilder calls = new StringBuilder();
        StringBuilder methods = new StringBuilder();
        for (int i = 0; i < 120; i++) {
            calls.append(" m").append(i).append("();");
            methods.append(" void m").append(i).append("() {}\n");
        }
        Fixtures.write(
                root,
                "src/main/java/p/Long.java",
                "package p; class Long implements Step { public void run() {"
                        + calls
                        + " }\n"
                        + methods
                        + "}");
        String out = new Grammar(SourceIndex.build(root, 2)).answer("calls Step.run");
        assertTrue(out.contains("more (page 2)"), out);
        assertTrue(out.contains("Long.run()"), out);
    }

    private static Grammar siblings(Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Sib.java",
                """
                package p;
                class Base { public void save() {} }
                class One extends Base { void own() { save(); } }
                class OneMore extends One { @Override public void save() {} }
                class Two extends Base { @Override public void save() {} }
                class Use {
                  One one;
                  void field() { one.save(); }
                  void fresh() { new One().save(); }
                }
                """);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void anInheritedMethodReachesNoOverrideOfASiblingClass(@TempDir Path root) throws Exception {
        Grammar g = siblings(root);
        for (String asked : List.of("calls Use.field", "calls One.own")) {
            String out = g.answer(asked);
            assertTrue(out.contains("Base.save()"), out);
            assertTrue(out.contains("OneMore.save()"), out);
            assertFalse(out.contains("Two.save()"), out);
        }
        assertTrue(g.answer("used_by Two.save").contains("used_by (0)"));
    }

    @Test
    void aFreshObjectReachesNoOverrideBelowItsClass(@TempDir Path root) throws Exception {
        Grammar g = siblings(root);
        assertFalse(g.answer("calls Use.fresh").contains("OneMore.save()"));
        String out = g.answer("used_by OneMore.save");
        assertTrue(out.contains("Use.field()"), out);
        assertFalse(out.contains("Use.fresh()"), out);
    }
}
