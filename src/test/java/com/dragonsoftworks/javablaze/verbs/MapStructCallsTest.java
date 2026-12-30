package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** The helpers MapStruct calls by qualifier, by type, and as before/after mapping callbacks. */
class MapStructCallsTest {

    private static final String SAMPLE =
            """
            package app;
            import org.mapstruct.*;
            import org.springframework.security.crypto.password.PasswordEncoder;
            record UserForm(String login, String password, String team) {}
            record Team(String name) {}
            record User(String login, String passwordHash, Team team) {}
            @Mapper(componentModel = "spring", uses = Encoding.class)
            interface UserMapper {
                @Mapping(target = "passwordHash", source = "password", qualifiedByName = "encode")
                User toEntity(UserForm form);
                default Team toTeam(String name) { return new Team(name); }
            }
            class Encoding {
                private final PasswordEncoder encoder;
                Encoding(PasswordEncoder encoder) { this.encoder = encoder; }
                @Named("encode") public String encode(String raw) { return encoder.encode(raw); }
            }
            """;

    private static Grammar project(Path root, String source) throws Exception {
        Fixtures.write(root, "src/main/java/app/M.java", source);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void theSampleMapperCallsQualifiedAndTypedHelpers(@TempDir Path root) throws Exception {
        Grammar g = project(root, SAMPLE);
        String encode = FlatRows.of(g.answer("used_by Encoding.encode"));
        String team = FlatRows.of(g.answer("used_by UserMapper.toTeam"));
        String calls = FlatRows.of(g.answer("calls UserMapper.toEntity"));
        assertTrue(encode.contains("UserMapper.toEntity") && encode.contains("[by name]"), encode);
        assertTrue(team.contains("UserMapper.toEntity") && team.contains("[by name]"), team);
        assertTrue(calls.contains("Encoding.encode"), calls);
        assertTrue(calls.contains("UserMapper.toTeam"), calls);
        assertTrue(calls.contains("[by name]"), calls);
    }

    @Test
    void ownQualifiedMethodsAndUsedTypeHelpersAreCalled(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import org.mapstruct.*;
                record In(String raw, String other) {}
                record Out(String value, Other other) {}
                record Other(String text) {}
                class Converters {
                    @Named("make") public String make(String value) { return value; }
                    public Other toOther(String value) { return new Other(value); }
                }
                @Mapper(uses = Converters.class)
                interface MyMapper {
                    @Mapping(target = "value", source = "raw", qualifiedByName = "make")
                    Out map(In in);
                    @Named("own")
                    default String own(String value) { return value; }
                }
                """;
        Grammar g = project(root, source);
        assertTrue(FlatRows.of(g.answer("used_by Converters.make")).contains("MyMapper.map(In)"));
        assertTrue(
                FlatRows.of(g.answer("used_by Converters.toOther")).contains("MyMapper.map(In)"));
        assertTrue(
                FlatRows.of(g.answer("used_by MyMapper.own")).contains("used_by (0)"),
                FlatRows.of(g.answer("used_by MyMapper.own")));
    }

    @Test
    void twoConvertingMethodsOfOneTypeGiveNoRow(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import org.mapstruct.*;
                record In(String name) {}
                record Out(Team team) {}
                record Team(String name) {}
                @Mapper(uses = First.class)
                interface Ambiguous {
                    Out map(In in);
                    default Team second(String name) { return new Team(name); }
                }
                class First {
                    public Team first(String name) { return new Team(name); }
                }
                """;
        Grammar g = project(root, source);
        assertTrue(
                FlatRows.of(g.answer("calls Ambiguous.map")).startsWith("calls (0)"),
                FlatRows.of(g.answer("calls Ambiguous.map")));
        String first = FlatRows.of(g.answer("used_by First.first"));
        assertTrue(first.contains("used_by (0)"), first);
        assertFalse(first.contains("Ambiguous.map"), first);
    }

    @Test
    void lifecycleMethodsAreCalledByMappingsWhoseTypesFit(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import org.mapstruct.*;
                record Form(String name) {}
                record User(String name) {}
                record Unrelated(int count) {}
                @Mapper(uses = Hooks.class)
                interface Lifecycle {
                    User toUser(Form form);
                    Unrelated toUnrelated(Unrelated value);
                    @BeforeMapping
                    default void before(Form form) {}
                    @AfterMapping
                    default void after(@MappingTarget User user) {}
                }
                class Hooks {
                    @AfterMapping
                    public void afterOther(Form form) {}
                }
                """;
        Grammar g = project(root, source);
        String before = FlatRows.of(g.answer("used_by Lifecycle.before"));
        String after = FlatRows.of(g.answer("used_by Lifecycle.after"));
        String hook = FlatRows.of(g.answer("used_by Hooks.afterOther"));
        assertTrue(before.contains("Lifecycle.toUser") && before.contains("[by name]"), before);
        assertFalse(before.contains("toUnrelated"), before);
        assertTrue(after.contains("Lifecycle.toUser") && after.contains("[by name]"), after);
        assertTrue(hook.contains("Lifecycle.toUser") && hook.contains("[by name]"), hook);
        String calls = FlatRows.of(g.answer("calls Lifecycle.toUser"));
        assertTrue(
                calls.contains("Lifecycle.before")
                        && calls.contains("Lifecycle.after")
                        && calls.contains("Hooks.afterOther"),
                calls);
    }
}
