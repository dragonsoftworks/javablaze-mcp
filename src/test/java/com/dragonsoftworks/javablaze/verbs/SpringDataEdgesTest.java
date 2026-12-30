package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Edge cases of derived query names and projection getters. */
class SpringDataEdgesTest {

    private static final String BOX =
            """
            package p;
            import java.util.List;
            import org.springframework.data.jpa.repository.JpaRepository;
            class Box {
              String code;
              String email;
              String name;
              boolean active;
              String brandName;
              String limeAndwater;
              String colorOranger;
              String emailOrname;
              String inside;
              Address address;
              List<Address> addresses;
              Box child;
            }
            class Address { String city; }
            interface BoxRepo extends JpaRepository<Box, Long> {
              @Deprecated @Query("select b from Box b where b.email = :e")
              java.util.List<Box> findByAnnotated(String e);
              Box findBy();
              Box findByOrderByEmail();
              Box findByEmailOrderBy();
              Box findByEmailOrderByx();
              Box findByEmailOrderByNameAsc();
              Box findByEmailOrderByNope();
              Box findByEmailOrderByAddressCity();
              Box findByEmailOrderByAddressNope();
              Box searchByEmail();
              Box getByEmail();
              Box queryByEmail();
              Box streamByEmail();
              Box readByEmail();
              boolean existsByEmail();
              long removeByEmail();
              Box countByEmail();
              Box findByEmailAnd();
              Box findByLimeAndwater();
              Box findByColorOranger();
              Box findByEmailOr();
              Box findByEmailOrName();
              Box findByEmailOrname();
              Box findByAddressNope();
              Box findByEmailInside();
              Box findByEmailIn();
              Box findByEmailInList();
              Box findByEmailExtra();
              Box findNothingByMissing();
              Box xxByEmail();
              Box byName();
            }
            """;

    private static final String NODE =
            """
            package p;
            import org.springframework.beans.factory.annotation.Value;
            import org.springframework.data.jpa.repository.JpaRepository;
            class Node {
              String email;
              String code;
              boolean active;
              Address address;
              Node child;
            }
            class Address { String city; }
            interface NodeRepo extends JpaRepository<Node, Long> {
              java.util.List<NodeView> views(String e);
              java.util.List<ValueView> values(String e);
              java.util.List<RecursiveView> recursive(String e);
              java.util.List<NodeDto> dtos(String e);
              Node findByEmail(String e);
            }
            interface NodeView {
              String getEmail();
              String get();
              String getMissing();
              String getWithParam(int n);
              default String getDefault() { return ""; }
              String label();
              AddressView getAddress();
            }
            interface AddressView { String getCity(); }
            interface ValueView {
              @Value("#{target.email.deep}") String getEmailDeep();
              @Value("#{target.address.nope}") String getAddressNope();
              @Value("#{target.email}") String getEmail();
              @Value("no target here") String getPlain();
              @Value("#{target.code + target.code}") String getDupCode();
            }
            interface RecursiveView {
              String getEmail();
              RecursiveView getChild();
            }
            class NodeDto {
              NodeDto(int x) {}
              String getCode() { return null; }
              String get() { return null; }
              String is() { return null; }
              String label() { return null; }
              boolean isActive() { return true; }
              String getWithParam(int x) { return null; }
            }
            """;

    private static String ask(Path root, String question) throws Exception {
        return FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer(question));
    }

    @Test
    void derivedNamesWithOddKeywordsPrefixesAndPathsReadTheirProperties(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "p/Box.java", BOX);
        String email = ask(root, "used_by Box.email");
        for (String method :
                new String[] {
                    "findByOrderByEmail",
                    "findByEmailOrderBy",
                    "findByEmailOrderByx",
                    "findByEmailOrderByNameAsc",
                    "findByEmailOrderByNope",
                    "findByEmailOrderByAddressCity",
                    "findByEmailOrderByAddressNope",
                    "searchByEmail",
                    "getByEmail",
                    "queryByEmail",
                    "streamByEmail",
                    "readByEmail",
                    "existsByEmail",
                    "removeByEmail",
                    "countByEmail",
                    "findByEmailAnd",
                    "findByEmailOr",
                    "findByEmailOrName",
                    "findByEmailInside",
                    "findByEmailIn",
                    "findByEmailInList",
                    "findByEmailExtra"
                }) {
            assertTrue(email.contains(method), method + "\n" + email);
        }
        String name = ask(root, "used_by Box.name");
        assertTrue(name.contains("findByEmailOrderByNameAsc"), name);
        assertTrue(name.contains("findByEmailOrName"), name);
        assertTrue(ask(root, "used_by Box.limeAndwater").contains("findByLimeAndwater"));
        assertTrue(ask(root, "used_by Box.colorOranger").contains("findByColorOranger"));
        assertTrue(ask(root, "used_by Box.emailOrname").contains("findByEmailOrname"));
        assertTrue(ask(root, "used_by Address.city").contains("findByEmailOrderByAddressCity"));
        assertFalse(email.contains("byName"), email);
        assertFalse(email.contains("xxByEmail"), email);
        assertFalse(email.contains("findByAnnotated"), email);
    }

    @Test
    void projectionGettersValuesCyclesAndDtosReadEntityProperties(@TempDir Path root)
            throws Exception {
        Fixtures.write(root, "p/Node.java", NODE);
        String email = ask(root, "used_by Node.email");
        assertTrue(email.contains("NodeView.getEmail"), email);
        assertTrue(email.contains("ValueView.getEmail"), email);
        assertTrue(email.contains("RecursiveView.getEmail"), email);
        assertFalse(email.contains("NodeView.getWithParam"), email);
        assertFalse(email.contains("NodeView.getDefault"), email);
        assertTrue(ask(root, "used_by Node.code").contains("NodeDto.getCode"));
        assertTrue(ask(root, "used_by Node.active").contains("NodeDto.isActive"));
        assertTrue(ask(root, "used_by Node.address").contains("NodeView.getAddress"));
        assertTrue(ask(root, "used_by Address.city").contains("AddressView.getCity"));
        assertTrue(ask(root, "used_by Node.child").contains("RecursiveView.getChild"));
        assertFalse(ask(root, "used_by Node.email").contains("ValueView.getPlain"));
        assertTrue(ask(root, "used_by Node.email").contains("ValueView.getEmailDeep"));
    }
}
