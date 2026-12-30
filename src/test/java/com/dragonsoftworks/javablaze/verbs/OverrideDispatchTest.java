package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** A call goes to the overrides of the one declaration its static type and arguments choose. */
class OverrideDispatchTest {

    /** The subjects of an answer's rows, without their places. */
    private static List<String> rows(Grammar g, String question) {
        return FlatRows.of(g.answer(question))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(l -> l.strip().replaceFirst("\\S+\\s+", ""))
                .toList();
    }

    private static Grammar project(Path root, String text) throws Exception {
        Fixtures.write(root, "src/main/java/app/All.java", text);
        return new Grammar(SourceIndex.build(root, 2));
    }

    private static final String SERVICES =
            """
            package app;
            import java.util.*;
            interface Identified { Long getId(); }
            class Order implements Identified { public Long getId() { return 1L; } }
            class OrderDto {}
            abstract class CrudService<E extends Identified, D> {
              abstract E toEntity(D dto);
              abstract D toDto(E entity);
              void beforeSave(E entity) {}
              D create(D dto) {
                E entity = toEntity(dto);
                beforeSave(entity);
                return toDto(entity);
              }
            }
            class OrderService extends CrudService<Order, OrderDto> {
              @Override Order toEntity(OrderDto dto) { return new Order(); }
              @Override OrderDto toDto(Order order) { return new OrderDto(); }
              @Override void beforeSave(Order order) {}
              void beforeSave(String note) {}
              void beforeSave(Identified any) {}
            }
            interface Event {}
            record OrderPaid(Long id) implements Event {}
            interface Handler<E extends Event> { void handle(E event); }
            class OrderPaidHandler implements Handler<OrderPaid> {
              @Override public void handle(OrderPaid event) {}
            }
            class Bus {
              private final Map<Class<?>, Handler<?>> handlers = new HashMap<>();
              <E extends Event> void publish(E event) {
                Handler<E> handler = (Handler<E>) handlers.get(event.getClass());
                handler.handle(event);
              }
            }
            """;

    @Test
    void anOverrideOfABoundedVariableHasTheCallersOfItsBase(@TempDir Path root) throws Exception {
        Grammar g = project(root, SERVICES);
        List<String> create = List.of("CrudService.create(D)");
        assertEquals(create, rows(g, "used_by OrderService.toEntity"));
        assertEquals(create, rows(g, "used_by OrderService.toDto"));
        assertEquals(create, rows(g, "used_by OrderService.beforeSave(Order)"));
        assertEquals(List.of("Bus.publish(E)"), rows(g, "used_by OrderPaidHandler.handle"));
    }

    @Test
    void anOverloadOfTheSubclassIsNoOverride(@TempDir Path root) throws Exception {
        Grammar g = project(root, SERVICES);
        assertEquals(List.of(), rows(g, "used_by OrderService.beforeSave(String)"));
        assertEquals(List.of(), rows(g, "used_by OrderService.beforeSave(Identified)"));
        assertEquals(
                List.of(
                        "CrudService.toEntity(D)",
                        "OrderService.toEntity(OrderDto)",
                        "CrudService.beforeSave(E)",
                        "OrderService.beforeSave(Order)",
                        "CrudService.toDto(E)",
                        "OrderService.toDto(Order)"),
                rows(g, "calls CrudService.create depth 1"));
    }

    @Test
    void typeArgumentsAreCarriedThroughTheTypesBetween(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        interface Shape {}
                        class Circle implements Shape {}
                        class Square implements Shape {}
                        interface Painter<A, S extends Shape> { void paint(A at, S shape); }
                        abstract class Named<X extends Shape> implements Painter<String, X> {
                          public void paint(String at, X shape) {}
                        }
                        class Circles extends Named<Circle> {
                          @Override public void paint(String at, Circle shape) {}
                          public void paint(String at, Square shape) {}
                        }
                        class Plain implements Painter {
                          @Override public void paint(Object at, Shape shape) {}
                          public void paint(String at, Shape shape) {}
                        }
                        class Desk {
                          <S extends Shape> void all(Painter<String, S> p, S s) { p.paint("a", s); }
                        }
                        """);
        List<String> all = List.of("Desk.all(Painter,S)");
        assertEquals(all, rows(g, "used_by Named.paint"));
        assertEquals(all, rows(g, "used_by Circles.paint(String,Circle)"));
        assertEquals(List.of(), rows(g, "used_by Circles.paint(String,Square)"));
        assertEquals(all, rows(g, "used_by Plain.paint(Object,Shape)"));
        assertEquals(List.of(), rows(g, "used_by Plain.paint(String,Shape)"));
    }

    @Test
    void aGenericMethodIsOverriddenByItsOwnShapeOrItsErasure(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        class Node {}
                        class Leaf extends Node {}
                        class Visitor {
                          <T extends Node> void visit(T node) {}
                          <T> void each(T[] nodes) {}
                        }
                        class Same extends Visitor {
                          @Override <N extends Node> void visit(N node) {}
                          @Override <N> void each(N[] nodes) {}
                        }
                        class Erased extends Visitor {
                          @Override void visit(Node node) {}
                          void visit(Leaf node) {}
                          @Override void each(Object... nodes) {}
                          void each(Leaf[] nodes) {}
                        }
                        class Walk {
                          void go(Visitor v, Leaf leaf, Leaf[] all) { v.visit(leaf); v.each(all); }
                        }
                        """);
        List<String> go = List.of("Walk.go(Visitor,Leaf,Leaf[])");
        assertEquals(go, rows(g, "used_by Same.visit"));
        assertEquals(go, rows(g, "used_by Same.each"));
        assertEquals(go, rows(g, "used_by Erased.visit(Node)"));
        assertEquals(List.of(), rows(g, "used_by Erased.visit(Leaf)"));
        assertEquals(go, rows(g, "used_by Erased.each(Object...)"));
        assertEquals(List.of(), rows(g, "used_by Erased.each(Leaf[])"));
    }

    @Test
    void theStaticTypeOfTheReceiverChoosesAmongItsOwnDeclarations(@TempDir Path root)
            throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        class Base { void put(Object o) {} }
                        class Sub extends Base {
                          @Override void put(Object o) {}
                          void put(String s) {}
                        }
                        class Use {
                          void base(Base b) { b.put("x"); }
                          void sub(Sub s) { s.put("x"); }
                        }
                        """);
        assertEquals(List.of("Use.base(Base)"), rows(g, "used_by Sub.put(Object)"));
        assertEquals(List.of("Use.sub(Sub)"), rows(g, "used_by Sub.put(String)"));
        assertEquals(List.of("Use.base(Base)"), rows(g, "used_by Base.put(Object)"));
    }

    @Test
    void aCallInsideAnInnerClassReachesTheOverridesOfTheOuter(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        abstract class Job {
                          abstract void step(int n);
                          Runnable later() {
                            return new Runnable() { public void run() { step(1); } };
                          }
                        }
                        class Print extends Job { @Override void step(int n) {} }
                        """);
        assertEquals(1, rows(g, "used_by Print.step").size());
        assertEquals(1, rows(g, "used_by Job.step").size());
    }

    @Test
    void aTypeVariableOfTheReceiverMeetsTheTypesBelowItsBound(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        interface Event {}
                        class Paid implements Event {}
                        class Sent implements Event {}
                        interface Handler<E extends Event> { void handle(E event); }
                        class PaidHandler implements Handler<Paid> { public void handle(Paid e) {} }
                        class SentHandler implements Handler<Sent> { public void handle(Sent e) {} }
                        class Logged<X extends Event> implements Handler<X> { public void handle(X e) {} }
                        class Bus {
                          <E extends Event> void any(Handler<E> h, E e) { h.handle(e); }
                          <S extends Sent> void sent(Handler<S> h, S s) { h.handle(s); }
                          void paid(Handler<Paid> h, Paid p) { h.handle(p); }
                        }
                        """);
        String any = "Bus.any(Handler,E)";
        String sent = "Bus.sent(Handler,S)";
        String paid = "Bus.paid(Handler,Paid)";
        assertEquals(List.of(any, paid), rows(g, "used_by PaidHandler.handle"));
        assertEquals(List.of(any, sent), rows(g, "used_by SentHandler.handle"));
        assertEquals(List.of(any, sent, paid), rows(g, "used_by Logged.handle"));
    }
}
