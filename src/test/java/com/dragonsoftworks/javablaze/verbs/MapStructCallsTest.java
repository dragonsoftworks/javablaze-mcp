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
    void aTestOfTheMapperIsATestOfAFieldTheMapperReadsByName(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/test/java/app/UserMapperTest.java",
                """
                package app;
                import org.junit.jupiter.api.Test;
                class UserMapperTest {
                    UserMapper mapper;
                    @Test void maps() { mapper.toEntity(null); }
                }
                """);
        String tests = project(root, SAMPLE).answer("tests UserForm.password");
        assertTrue(tests.contains("UserMapperTest"), tests);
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

    private static final String LISTS =
            """
            package app;
            import org.mapstruct.*;
            import java.util.*;
            class Item { String name; }
            class ItemDto { String name; }
            class Order { List<Item> items; Set<Item> extras; }
            class OrderDto { List<ItemDto> items; List<ItemDto> extras; }
            class Label { static String of(String s) { return s; } }
            interface EntityMapper<D, E> { D toDto(E entity); List<D> toDtos(List<E> entities); }
            @Mapper interface ItemMapper extends EntityMapper<ItemDto, Item> {
                @AfterMapping default void label(@MappingTarget ItemDto dto) { Label.of(""); }
            }
            @Mapper(uses = ItemMapper.class) interface OrderMapper { OrderDto toOrder(Order order); }
            class Orders { OrderMapper mapper; OrderDto get(Order o) { return mapper.toOrder(o); } }
            """;

    @Test
    void theElementsOfAListAreMappedByTheMethodForThem(@TempDir Path root) throws Exception {
        Grammar g = project(root, LISTS);
        String one = FlatRows.of(g.answer("used_by EntityMapper.toDto"));
        assertTrue(one.contains("EntityMapper.toDtos"), one);
        String many = FlatRows.of(g.answer("used_by EntityMapper.toDtos"));
        assertTrue(many.contains("OrderMapper.toOrder"), many);
    }

    @Test
    void aHelperIsFollowedAtEveryDepthAndByTheTestsTool(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/test/java/app/OrdersTest.java",
                "package app; import org.junit.jupiter.api.Test; class OrdersTest {\n"
                        + " @Test void gets() { new Orders().get(new Order()); }\n}\n");
        Grammar g = project(root, LISTS);
        String up = FlatRows.of(g.answer("used_by Label.of depth 5"));
        assertTrue(up.contains("EntityMapper.toDto"), up);
        assertTrue(up.contains("Orders.get"), up);
        String tests = g.answer("tests EntityMapper.toDtos");
        assertTrue(tests.contains("OrdersTest"), tests);
    }

    @Test
    void aQualifierPicksItsMethodWhateverTheTypes(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import org.mapstruct.*;
                        class Form { String name; }
                        class Team { String name; }
                        class User { String name; Team team; Object raw; }
                        @Mapper interface UserMapper {
                            @Mapping(target = "team", source = "teamId", qualifiedByName = "load")
                            @Mapping(target = "raw", source = "form.name", qualifiedByName = "raw")
                            User toUser(Form form, Long teamId);
                            @Named("load") default Team load(Number id, @Context Object db) { return null; }
                            @Named("raw") default Object raw(Object any) { return any; }
                        }
                        """);
        String calls = FlatRows.of(g.answer("calls UserMapper.toUser"));
        assertTrue(calls.contains("UserMapper.load"), calls);
        assertTrue(calls.contains("UserMapper.raw"), calls);
    }

    @Test
    void typesOfOneNameInTwoPackagesAreConverted(@TempDir Path root) throws Exception {
        Fixtures.write(
                root, "src/main/java/dto/Item.java", "package dto; public class Item { int n; }");
        Fixtures.write(
                root,
                "src/main/java/dto/Order.java",
                "package dto; public class Order { Item item; }");
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import org.mapstruct.*;
                        class Item { int n; }
                        class Order { Item item; }
                        @Mapper interface OrderMapper {
                            dto.Order toOrder(Order order);
                            dto.Item toItem(Item item);
                        }
                        """);
        String calls = FlatRows.of(g.answer("calls OrderMapper.toOrder"));
        assertTrue(calls.contains("OrderMapper.toItem"), calls);
    }

    @Test
    void aSourceSpreadOverTheTargetGivesItsPropertiesByName(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import org.mapstruct.*;
                        record Label(String text) {}
                        record Size(int width, String label, String note) {}
                        record Image(long id, Size size, String note) {}
                        record ImageResponse(long id, int width, Label label, String note) {}
                        @Mapper
                        interface ImageMapper {
                            @Mapping(target = ".", source = "size")
                            ImageResponse toResponse(Image image);
                            @Mapping(target = ".", source = "image.size")
                            @Mapping(target = "note", source = "note")
                            ImageResponse toNoted(Image image, String note);
                            @InheritInverseConfiguration(name = "toResponse")
                            Image toImage(ImageResponse response);
                            default Label toLabel(String text) { return new Label(text); }
                        }
                        """);
        String width = FlatRows.of(g.answer("used_by Size.width"));
        assertTrue(width.contains("ImageMapper.toResponse"), width);
        assertTrue(width.contains("ImageMapper.toNoted"), width);
        assertFalse(width.contains("ImageMapper.toImage"), width);
        String size = FlatRows.of(g.answer("used_by Image.size"));
        assertTrue(size.contains("ImageMapper.toResponse"), size);
        // the spread source comes before the parameter, a written mapping before both
        String near = FlatRows.of(g.answer("used_by Size.note"));
        assertTrue(near.contains("ImageMapper.toResponse"), near);
        assertFalse(near.contains("ImageMapper.toNoted"), near);
        String far = FlatRows.of(g.answer("used_by Image.note"));
        assertFalse(far.contains("ImageMapper.toResponse"), far);
        String label = FlatRows.of(g.answer("used_by ImageMapper.toLabel"));
        assertTrue(label.contains("ImageMapper.toResponse"), label);
        assertTrue(label.contains("ImageMapper.toNoted"), label);
    }

    private static final String EXPRESSIONS =
            """
            package app;
            import org.mapstruct.*;
            record Order(String tag) { String place() { return tag; } }
            record Dto(String place, String tag) {}
            class Tags { static String fallback() { return "none"; } }
            @Mapper
            interface Mapping1 {
                @Mapping(target = "place", expression = "java(order.place())")
                @Mapping(target = "tag", source = "tag", defaultExpression = "java(Tags.fallback())")
                Dto toDto(Order order);
            }
            class Service {
                Mapping1 mapper;
                Dto run(Order o) { return mapper.toDto(o); }
            }
            """;

    @Test
    void callsListsWhatAnExpressionCallsAlsoThroughACaller(@TempDir Path root) throws Exception {
        Grammar g = project(root, EXPRESSIONS);
        String direct = FlatRows.of(g.answer("calls Mapping1.toDto"));
        assertTrue(direct.contains("Order.place"), direct);
        String through = FlatRows.of(g.answer("calls Service.run"));
        assertTrue(through.contains("Order.place"), through);
    }

    @Test
    void aDefaultExpressionIsReadAndItsSourceStaysRead(@TempDir Path root) throws Exception {
        Grammar g = project(root, EXPRESSIONS);
        String used = FlatRows.of(g.answer("used_by Tags.fallback"));
        assertTrue(used.contains("Mapping1.toDto"), used);
        String calls = FlatRows.of(g.answer("calls Mapping1.toDto"));
        assertTrue(calls.contains("Tags.fallback"), calls);
        String tag = FlatRows.of(g.answer("used_by Order.tag"));
        assertTrue(tag.contains("Mapping1.toDto"), tag);
    }

    @Test
    void iterableAndMapQualifiersCallTheNamedHelpers(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import java.util.*;
                import org.mapstruct.*;
                @Mapper
                interface Names {
                    @IterableMapping(qualifiedByName = "upper")
                    List<String> all(List<String> in);
                    @MapMapping(keyQualifiedByName = "upper", valueQualifiedByName = "lower")
                    Map<String, String> both(Map<String, String> in);
                    @Named("upper") default String up(String s) { return s.toUpperCase(); }
                    @Named("lower") default String down(String s) { return s.toLowerCase(); }
                }
                """;
        Grammar g = project(root, source);
        String up = FlatRows.of(g.answer("used_by Names.up"));
        assertTrue(up.contains("Names.all") && up.contains("Names.both"), up);
        assertTrue(up.contains("[by name]"), up);
        String down = FlatRows.of(g.answer("used_by Names.down"));
        assertTrue(down.contains("Names.both") && !down.contains("Names.all"), down);
        String all = FlatRows.of(g.answer("calls Names.all"));
        assertTrue(all.contains("Names.up") && all.contains("[by name]"), all);
        String both = FlatRows.of(g.answer("calls Names.both"));
        assertTrue(both.contains("Names.up") && both.contains("Names.down"), both);
    }

    /** A setter Lombok generates has parameters nothing annotates. */
    @Test
    void aHelperWithGeneratedMethodsIsReadLikeAnyOther(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import lombok.*;
                        import org.mapstruct.*;
                        record Form(String tag) {}
                        class Entity { public Integer tag; }
                        @Data class Tags {
                            private String prefix;
                            public Integer number(String tag) { return 1; }
                        }
                        @Mapper(uses = Tags.class)
                        interface FormMapper {
                            @Mapping(target = "tag", source = "tag")
                            Entity toEntity(Form form);
                            @AfterMapping
                            default void after(Form form, @MappingTarget Entity entity) {}
                        }
                        """);
        String calls = FlatRows.of(g.answer("calls FormMapper.toEntity"));
        assertTrue(calls.contains("Tags.number") && calls.contains("FormMapper.after"), calls);
        assertFalse(calls.contains("setPrefix"), calls);
    }
}
