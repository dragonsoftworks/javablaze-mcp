package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

/** What the JDK or a web framework calls has no caller in the sources and is not unused. */
class UnusedPlatformTest {

    @TempDir Path root;

    private List<String> unused() throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("unused"))
                .lines()
                .filter(l -> l.startsWith("  "))
                .map(String::strip)
                .toList();
    }

    @Test
    void serializationCallsItsOwnMethods() throws Exception {
        Fixtures.write(
                root,
                "p/Money.java",
                """
                package p;
                import java.io.*;
                @Entity class Refs { Money a; Plain b; Bulk c; }
                class Money implements Serializable {
                  private static final long serialVersionUID = 1L;
                  private int cents;
                  private boolean paid;
                  static int spare;
                  public int getCents() { return cents; }
                  public void setCents(int c) { cents = c; }
                  public boolean isPaid() { return paid; }
                  static int getSpare() { return 0; }
                  private void writeObject(ObjectOutputStream out) {}
                  private void readObject(ObjectInputStream in) {}
                  private void readObjectNoData() {}
                  private Object readResolve() { return this; }
                  protected Object writeReplace() { return this; }
                  private void readObject(String in) {}
                  void idle() {}
                }
                class Plain {
                  private void readObject(java.io.ObjectInputStream in) {}
                }
                class Bulk implements Externalizable {
                  public Bulk() {}
                  public void writeExternal(ObjectOutput out) {}
                  public void readExternal(ObjectInput in) {}
                  void idle() {}
                }
                """);
        assertEquals(
                List.of(
                        "p/Money.java:8  Money.spare",
                        "p/Money.java:12  Money.getSpare()",
                        "p/Money.java:18  Money.readObject(String)",
                        "p/Money.java:19  Money.idle()",
                        "p/Money.java:22  Plain.readObject(ObjectInputStream)",
                        "p/Money.java:28  Bulk.idle()"),
                unused());
    }

    @Test
    void theJdkCallsWhatOverridesItAndWhatItStarts() throws Exception {
        Fixtures.write(
                root,
                "p/Old.java",
                """
                package p;
                @Entity class Refs { Old a; Tree b; Res c; Rec d; }
                class Old {
                  public String toString() { return ""; }
                  public boolean equals(Object o) { return false; }
                  public int hashCode() { return 1; }
                  protected void finalize() {}
                  public String toString(int width) { return ""; }
                  public boolean equals(Old o) { return false; }
                }
                class Tree implements Comparable<Tree> {
                  public int compareTo(Tree t) { return 0; }
                  void inner() {}
                }
                class Res implements AutoCloseable {
                  public void close() {}
                  private void hid() {}
                }
                record Rec(int x) {
                  public String toString() { return ""; }
                  int twice() { return 2 * x; }
                }
                class Agent {
                  public static void premain(String args, java.lang.instrument.Instrumentation i) {}
                  public static void agentmain(String args) {}
                  static void stay() {}
                }
                """);
        assertEquals(
                List.of(
                        "p/Old.java:8  Old.toString(int)",
                        "p/Old.java:9  Old.equals(Old)",
                        "p/Old.java:13  Tree.inner()",
                        "p/Old.java:17  Res.hid()",
                        "p/Old.java:21  Rec.twice()",
                        "p/Old.java:26  Agent.stay()"),
                unused());
    }

    @Test
    void theAccessorsOfWhatAnInheritedGenericRouteCarriesAreBound() throws Exception {
        Fixtures.write(
                root,
                "q/Web.java",
                """
                package q;
                import org.springframework.web.bind.annotation.*;
                interface Crud<I, O> {
                  @PostMapping("/save") default O save(@RequestBody I in) { return null; }
                }
                abstract class Mid<X> implements java.io.Closeable, Crud<X, java.util.List<Reply>> {}
                @RestController class OrderCtl extends q.Mid<Order> {}
                @Entity class Refs { Order a; Line b; Reply c; Lonely d; }
                class Order {
                  private String name;
                  private Line line;
                  public String getName() { return name; }
                  public void setName(String n) { name = n; }
                  void dead() {}
                }
                class Line { int qty; public int getQty() { return qty; } }
                class Reply { boolean done; public boolean isDone() { return done; } }
                class Lonely {
                  int qty;
                  public int getQty() { return qty; }
                }
                """);
        assertEquals(
                List.of("q/Web.java:14  Order.dead()", "q/Web.java:20  Lonely.getQty()"), unused());
    }
}
