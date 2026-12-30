package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.Bean;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Spring Data derived queries and the entity properties their method names read. */
public final class SpringData {

    private static final String QUERY = "Query";

    /** The repository base interfaces whose first type argument is the entity. */
    private static final Set<String> REPOSITORIES =
            Set.of(
                    "Repository",
                    "CrudRepository",
                    "ListCrudRepository",
                    "PagingAndSortingRepository",
                    "ListPagingAndSortingRepository",
                    "JpaRepository",
                    "MongoRepository",
                    "ReactiveCrudRepository",
                    "ReactiveMongoRepository",
                    "ReactiveSortingRepository",
                    "R2dbcRepository",
                    "ElasticsearchRepository",
                    "Neo4jRepository",
                    "CassandraRepository",
                    "GemfireRepository",
                    "JdbcRepository",
                    "KeyValueRepository");

    private static final List<String> PREFIXES =
            List.of(
                    "find", "read", "get", "query", "search", "stream", "count", "exists", "delete",
                    "remove");

    /** Keywords that end a property path before an operator or direction is written. */
    private static final List<String> OPERATORS =
            List.of(
                    "AllIgnoreCase",
                    "GreaterThanEqual",
                    "LessThanEqual",
                    "StartingWith",
                    "EndingWith",
                    "IsNotEmpty",
                    "IsNotNull",
                    "NotContaining",
                    "IgnoreCase",
                    "Containing",
                    "GreaterThan",
                    "LessThan",
                    "IsEmpty",
                    "IsNull",
                    "NotIn",
                    "NotLike",
                    "Between",
                    "Exists",
                    "Before",
                    "After",
                    "Within",
                    "Matches",
                    "Regex",
                    "Near",
                    "True",
                    "False",
                    "Like",
                    "Null",
                    "NotNull",
                    "Empty",
                    "NotEmpty",
                    "Equals",
                    "Not",
                    "Asc",
                    "Desc",
                    "In");

    /** A property of a type a derived query reads. */
    public record Step(FType owner, FMember member) {}

    /** One derived query method and the properties its method name reads. */
    public record Query(FMethod method, List<Step> steps) {}

    private SpringData() {}

    /** Whether a supertype simple name is one of the repository base interfaces. */
    public static boolean isRepository(String simple) {
        return REPOSITORIES.contains(simple);
    }

    /** All derived query methods among the types, with the property steps each reads. */
    public static List<Query> queries(Stream<Bean> types) {
        List<Query> out = new ArrayList<>();
        types.filter(t -> !entities(t).isEmpty())
                .flatMap(t -> t.ancestry().stream())
                .forEach(t -> addQueries(t, out));
        return out;
    }

    private static void addQueries(Bean repository, List<Query> out) {
        List<Bean> entities = entities(repository);
        for (FMethod method : repository.type().methods) {
            if (derived(method)) {
                for (Bean entity : entities) {
                    List<Step> steps = steps(method, entity);
                    if (!steps.isEmpty()) {
                        out.add(new Query(method, steps));
                    }
                }
            }
            addProjection(repository, method, entities, out);
            addEntityGraph(method, entities, out);
        }
    }

    // regex: one named attribute node inside a named entity graph annotation
    private static final Pattern ATTRIBUTE_NODE =
            Pattern.compile("NamedAttributeNode\\s*\\(([^)]*)\\)");

    // regex: a quoted string inside annotation source
    private static final Pattern QUOTED = Pattern.compile("\"([^\"]+)\"");
    // regex: a named value attribute inside annotation source
    private static final Pattern VALUE_ATTRIBUTE = Pattern.compile("\\bvalue\\s*=\\s*\"([^\"]+)\"");

    /** The entity fields a method's {@code @EntityGraph} paths or named graph read. */
    private static void addEntityGraph(FMethod method, List<Bean> entities, List<Query> out) {
        Marker graph = marker(method, "EntityGraph");
        if (graph == null) {
            return;
        }
        List<String> paths = new ArrayList<>();
        for (String raw : graph.values().getOrDefault("attributePaths", List.of())) {
            String path = text(raw);
            if (path != null && !path.isBlank()) {
                paths.add(path);
            }
        }
        if (paths.isEmpty()) {
            List<String> names = new ArrayList<>();
            for (String key : List.of("value", "name")) {
                for (String raw : graph.values().getOrDefault(key, List.of())) {
                    String name = text(raw);
                    if (name != null && !name.isBlank()) {
                        names.add(name);
                    }
                }
            }
            for (Bean entity : entities) {
                namedGraphPaths(entity.type(), names, paths);
            }
        }
        if (paths.isEmpty()) {
            return;
        }
        for (Bean entity : entities) {
            List<Step> steps = new ArrayList<>();
            for (String path : paths) {
                for (Step step : propertySteps(entity, path)) {
                    if (!steps.contains(step)) {
                        steps.add(step);
                    }
                }
            }
            if (!steps.isEmpty()) {
                out.add(new Query(method, steps));
            }
        }
    }

    private static @Nullable Marker marker(FMethod method, String simple) {
        for (Marker m : method.markers) {
            if (simple.equals(m.simple())) {
                return m;
            }
        }
        return null;
    }

    private static @Nullable String text(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        return Marker.isString(raw) ? raw.substring(1) : raw;
    }

    /** The attribute paths of the named graphs of an entity that these names pick. */
    private static void namedGraphPaths(FType entity, List<String> names, List<String> out) {
        if (names.isEmpty()) {
            return;
        }
        for (Marker m : entity.markers) {
            if (!"NamedEntityGraph".equals(m.simple())) {
                continue;
            }
            String name = null;
            for (String raw : m.values().getOrDefault("name", List.of())) {
                name = text(raw);
            }
            if (name == null || !names.contains(name)) {
                continue;
            }
            for (String raw : m.values().getOrDefault("attributeNodes", List.of())) {
                if (raw == null) {
                    continue;
                }
                Matcher node = ATTRIBUTE_NODE.matcher(raw);
                while (node.find()) {
                    String args = node.group(1);
                    Matcher value = VALUE_ATTRIBUTE.matcher(args);
                    if (value.find()) {
                        out.add(value.group(1));
                        continue;
                    }
                    Matcher quoted = QUOTED.matcher(args);
                    if (quoted.find()) {
                        out.add(quoted.group(1));
                    }
                }
            }
        }
    }

    private static final Pattern TARGET =
            Pattern.compile("target\\.([A-Za-z_$][\\w$]*(?:\\.[A-Za-z_$][\\w$]*)*)");

    /** The getters of a projection a method returns read the matching entity fields. */
    private static void addProjection(
            Bean repository, FMethod method, List<Bean> entities, List<Query> out) {
        Bean projection = repository.returned(method).orElse(null);
        if (projection == null) {
            return;
        }
        if (projection.type().isInterface) {
            Set<String> seen = new HashSet<>();
            for (Bean entity : entities) {
                projection(projection, entity, out, seen);
            }
            return;
        }
        if (entities.stream().anyMatch(e -> e.type() == projection.type())) {
            return;
        }
        for (Bean entity : entities) {
            dtoProjection(projection, entity, out);
        }
    }

    private static void projection(
            Bean projection, Bean entity, List<Query> out, Set<String> seen) {
        String key = projection.type().fqn + "|" + entity.type().fqn;
        if (!seen.add(key)) {
            return;
        }
        try {
            for (Bean.Declared declared : projection.methods()) {
                FMethod getter = declared.method();
                if (getter.params.isEmpty()) {
                    addGetter(projection, entity, getter, out, seen);
                }
            }
        } finally {
            seen.remove(key);
        }
    }

    private static void addGetter(
            Bean projection, Bean entity, FMethod getter, List<Query> out, Set<String> seen) {
        if (getter.valueLiteral != null) {
            List<Step> steps = targetSteps(entity, getter.valueLiteral);
            if (!steps.isEmpty()) {
                out.add(new Query(getter, steps));
            }
            return;
        }
        if (!getter.isAbstract) {
            return;
        }
        String name = propertyOf(getter.name);
        if (name == null) {
            return;
        }
        Bean.Property property = entity.property(name).orElse(null);
        if (property == null) {
            return;
        }
        if (property.member() != null) {
            out.add(new Query(getter, List.of(new Step(property.owner(), property.member()))));
        }
        Bean nested = projection.returned(getter).orElse(null);
        if (nested != null && nested.type().isInterface) {
            property.held().ifPresent(value -> projection(nested, value, out, seen));
        }
    }

    private static List<Step> targetSteps(Bean entity, String expression) {
        List<Step> out = new ArrayList<>();
        Matcher matcher = TARGET.matcher(expression);
        while (matcher.find()) {
            for (Step step : propertySteps(entity, matcher.group(1))) {
                if (!out.contains(step)) {
                    out.add(step);
                }
            }
        }
        return out;
    }

    private static List<Step> propertySteps(Bean root, String path) {
        List<Step> out = new ArrayList<>();
        Bean cur = root;
        for (String part : path.split("\\.")) {
            if (cur == null) {
                break;
            }
            Bean.Property property = cur.property(part).orElse(null);
            if (property == null) {
                break;
            }
            if (property.member() != null) {
                out.add(new Step(property.owner(), property.member()));
            }
            cur = property.held().orElse(null);
        }
        return out;
    }

    private static void dtoProjection(Bean dto, Bean entity, List<Query> out) {
        for (Bean.Declared declared : dto.methods()) {
            FMethod getter = declared.method();
            if (!getter.params.isEmpty()) {
                continue;
            }
            String name = getter.recordAccessor ? getter.name : propertyOf(getter.name);
            if (name == null) {
                continue;
            }
            Bean.Property property = entity.property(name).orElse(null);
            if (property != null && property.member() != null) {
                out.add(new Query(getter, List.of(new Step(property.owner(), property.member()))));
            }
        }
    }

    /** The property a projection getter of that name reads, or null for another method. */
    private static String propertyOf(String method) {
        String stem;
        if (method.startsWith("get") && method.length() > 3) {
            stem = method.substring(3);
        } else if (method.startsWith("is") && method.length() > 2) {
            stem = method.substring(2);
        } else {
            return null;
        }
        return decapitalize(stem);
    }

    /** The entity types of a repository, following generic base interfaces. */
    private static List<Bean> entities(Bean repository) {
        return repository.ancestry().stream()
                .flatMap(t -> t.libraryArgument(REPOSITORIES).stream())
                .toList();
    }

    /**
     * Whether a method is a derived query: named as one, without a body and not annotated Query.
     */
    public static boolean derived(FMethod method) {
        if (method == null || method.name == null || !method.isAbstract) {
            return false;
        }
        for (String a : method.annotationLines.keySet()) {
            if (QUERY.equals(Names.simple(a))) {
                return false;
            }
        }
        return byIndex(method.name) >= 0;
    }

    /** The property steps a derived query method name reads from the entity. */
    private static List<Step> steps(FMethod method, Bean entity) {
        int by = byIndex(method.name);
        if (by < 0) {
            return List.of();
        }
        String rest = method.name.substring(by + 2);
        if (rest.isEmpty()) {
            return List.of();
        }
        String criteria = rest;
        String order = "";
        int ob = indexOfOrderBy(rest);
        if (ob >= 0) {
            criteria = rest.substring(0, ob);
            order = rest.substring(ob + 7);
        }
        List<Step> out = new ArrayList<>();
        if (!criteria.isEmpty()) {
            for (String part : splitConditions(criteria)) {
                out.addAll(pathSteps(part, entity));
            }
        }
        if (!order.isEmpty()) {
            out.addAll(orderSteps(order, entity));
        }
        return out;
    }

    private static int byIndex(String name) {
        for (int i = 2; i + 2 <= name.length(); i++) {
            if (name.startsWith("By", i)) {
                String head = name.substring(0, i);
                for (String prefix : PREFIXES) {
                    if (head.length() >= prefix.length() && head.startsWith(prefix)) {
                        return i;
                    }
                }
            }
        }
        return -1;
    }

    private static int indexOfOrderBy(String rest) {
        for (int i = 0; i + 7 <= rest.length(); i++) {
            if (rest.startsWith("OrderBy", i)
                    && (i + 7 == rest.length() || Character.isUpperCase(rest.charAt(i + 7)))) {
                return i;
            }
        }
        return -1;
    }

    private static List<String> splitConditions(String rest) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 1; i < rest.length(); i++) {
            if (rest.startsWith("And", i)
                    && i + 3 < rest.length()
                    && Character.isUpperCase(rest.charAt(i + 3))) {
                out.add(rest.substring(start, i));
                start = i + 3;
                i += 2;
            } else if (rest.startsWith("Or", i)
                    && i + 2 < rest.length()
                    && Character.isUpperCase(rest.charAt(i + 2))) {
                out.add(rest.substring(start, i));
                start = i + 2;
                i += 1;
            }
        }
        if (start < rest.length()) {
            out.add(rest.substring(start));
        }
        return out;
    }

    private static List<Step> pathSteps(String token, Bean root) {
        List<Step> out = new ArrayList<>();
        Bean cur = root;
        String left = token;
        while (!left.isEmpty() && cur != null) {
            if (!out.isEmpty() && startsOperator(left)) {
                break;
            }
            Match match = longest(cur, left);
            if (match == null) {
                break;
            }
            if (match.prop.member() != null) {
                out.add(new Step(match.prop.owner(), match.prop.member()));
            }
            left = afterProperty(left, match);
            if (left.isEmpty() || startsOperator(left)) {
                break;
            }
            if (match.prop.held().isEmpty()) {
                break;
            }
            cur = match.prop.held().orElseThrow();
        }
        return out;
    }

    private static List<Step> orderSteps(String order, Bean root) {
        List<Step> out = new ArrayList<>();
        Bean cur = root;
        String left = order;
        while (!left.isEmpty()) {
            if (left.startsWith("Asc")) {
                left = left.substring(3);
                cur = root;
                continue;
            }
            if (left.startsWith("Desc")) {
                left = left.substring(4);
                cur = root;
                continue;
            }
            Match match = longest(cur, left);
            if (match == null) {
                break;
            }
            if (match.prop.member() != null) {
                out.add(new Step(match.prop.owner(), match.prop.member()));
            }
            left = afterProperty(left, match);
            if (left.isEmpty() || left.startsWith("Asc") || left.startsWith("Desc")) {
                continue;
            }
            if (match.prop.held().isEmpty()) {
                break;
            }
            cur = match.prop.held().orElseThrow();
        }
        return out;
    }

    /** What follows a property; an underscore may mark where the next one of the path begins. */
    private static String afterProperty(String left, Match match) {
        String rest = left.substring(match.length);
        return rest.startsWith("_") ? rest.substring(1) : rest;
    }

    private static boolean startsOperator(String left) {
        for (String op : OPERATORS) {
            if (left.startsWith(op)
                    && (left.length() == op.length()
                            || Character.isUpperCase(left.charAt(op.length())))) {
                return true;
            }
        }
        return false;
    }

    private record Match(int length, Bean.Property prop) {}

    private static Match longest(Bean bean, String token) {
        for (int n = token.length(); n >= 1; n--) {
            Optional<Bean.Property> found =
                    bean.propertyIgnoringCase(decapitalize(token.substring(0, n)));
            if (found.isPresent()) {
                return new Match(n, found.orElseThrow());
            }
        }
        return null;
    }

    private static String decapitalize(String s) {
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }
}
