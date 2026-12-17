package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

class TypeUsersTest {

    private static void write(Path root, String rel, String text) throws Exception {
        Path p = root.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, text);
    }

    private static Grammar project(Path root) throws Exception {
        write(
                root,
                "p/CustomerEvent.java",
                "package p; public class CustomerEvent { CustomerEvent(Object c) {} }");
        write(
                root,
                "p/OrderEvent.java",
                "package p; public class OrderEvent { OrderEvent(Object c) {} }");
        write(
                root,
                "p/AddressListener.java",
                "package p; class AddressListener {\n"
                        + "  void changed(Object e) {\n"
                        + "    Sync.register(new Sync() { public void afterCommit() { Bus.publish(new CustomerEvent(e)); } });\n"
                        + "  }\n"
                        + "}");
        write(
                root,
                "p/PhoneListener.java",
                "package p; class PhoneListener {\n"
                        + "  void changed(Object e) {\n"
                        + "    Sync.register(new Sync() { public void afterCommit() { Bus.publish(new CustomerEvent(e)); } });\n"
                        + "  }\n"
                        + "}");
        write(
                root,
                "p/OrderListener.java",
                "package p; class OrderListener { void changed(Object e) { Bus.publish(new OrderEvent(e)); } }");
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void impactListsEveryPublisherOfAType(@TempDir Path root) throws Exception {
        String out = project(root).answer("impact CustomerEvent");
        assertTrue(out.contains("AddressListener.java:3"), out);
        assertTrue(out.contains("PhoneListener.java:3"), out);
        assertFalse(out.contains("OrderListener"), out);
    }

    @Test
    void callersOfATypeSaysWhichVerbListsItsUsers(@TempDir Path root) throws Exception {
        String out = project(root).answer("callers CustomerEvent");
        assertTrue(out.contains("impact CustomerEvent"), out);
        assertFalse(project(root).answer("callers NoSuchThing").contains("impact"));
    }
}
