package com.dragonsoftworks.javablaze.rules.spring;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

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

    /** All derived query methods among the types, with the property steps each reads. */
    public static List<Query> queries(
            Iterable<FType> allTypes, Function<String, List<FType>> types) {
        List<Query> out = new ArrayList<>();
        for (FType root : allTypes) {
            walk(root, Map.of(), new HashSet<>(), types, out);
        }
        return out;
    }

    private static void walk(
            FType type,
            Map<String, String> subst,
            Set<FType> path,
            Function<String, List<FType>> types,
            List<Query> out) {
        List<FType> entities = entities(type, subst, types, new HashSet<>());
        if (!entities.isEmpty()) {
            addQueries(type, entities, types, out);
        }
        for (int i = 0; i < type.supers.size(); i++) {
            if (REPOSITORIES.contains(type.supers.get(i))) {
                continue;
            }
            List<String> args = substituted(type, i, subst);
            for (FType up : resolve(type, i, types)) {
                if (path.add(up)) {
                    walk(up, bind(up, args), path, types, out);
                }
            }
        }
    }

    private static void addQueries(
            FType type,
            List<FType> entities,
            Function<String, List<FType>> types,
            List<Query> out) {
        for (FMethod method : type.methods) {
            if (!derived(method)) {
                continue;
            }
            for (FType entity : entities) {
                List<Step> steps = steps(method, entity, types);
                if (!steps.isEmpty()) {
                    out.add(new Query(method, steps));
                }
            }
        }
    }

    /** The entity types of a repository, following generic base interfaces. */
    private static List<FType> entities(
            FType type,
            Map<String, String> subst,
            Function<String, List<FType>> types,
            Set<FType> seen) {
        List<FType> out = new ArrayList<>();
        for (int i = 0; i < type.supers.size(); i++) {
            collectEntity(type, i, subst, types, seen, out);
        }
        return out;
    }

    private static void collectEntity(
            FType type,
            int i,
            Map<String, String> subst,
            Function<String, List<FType>> types,
            Set<FType> seen,
            List<FType> out) {
        String simple = type.supers.get(i);
        List<String> args = substituted(type, i, subst);
        if (REPOSITORIES.contains(simple)) {
            addEntity(args, types, out);
            return;
        }
        for (FType up : resolve(type, i, types)) {
            if (seen.add(up)) {
                out.addAll(entities(up, bind(up, args), types, seen));
            }
        }
    }

    private static void addEntity(
            List<String> args, Function<String, List<FType>> types, List<FType> out) {
        if (args.isEmpty()) {
            return;
        }
        FType entity = pick(args.get(0), types);
        if (entity != null) {
            out.add(entity);
        }
    }

    private static List<String> substituted(FType type, int i, Map<String, String> subst) {
        List<String> raw = i < type.superArgs.size() ? type.superArgs.get(i) : List.of();
        return raw.stream().map(a -> substitute(a, subst)).toList();
    }

    private static String substitute(String arg, Map<String, String> subst) {
        String cur = Objects.toString(arg, "").trim();
        for (int n = 0; n < 16; n++) {
            String next = subst.get(cur);
            if (next == null || next.equals(cur)) {
                break;
            }
            cur = next;
        }
        return cur;
    }

    private static Map<String, String> bind(FType up, List<String> args) {
        Map<String, String> out = new LinkedHashMap<>();
        int i = 0;
        for (String name : up.typeParams.keySet()) {
            if (i < args.size()) {
                out.put(name, args.get(i));
            }
            i++;
        }
        return out;
    }

    private static List<FType> resolve(FType type, int i, Function<String, List<FType>> types) {
        String path = i < type.superPaths.size() ? type.superPaths.get(i) : null;
        String simple = type.supers.get(i);
        List<FType> found = types.apply(path != null && path.contains(".") ? path : simple);
        if (found.size() > 1 && type.file != null) {
            List<FType> same =
                    found.stream()
                            .filter(t -> t.file != null && type.file.pkg.equals(t.file.pkg))
                            .toList();
            if (!same.isEmpty()) {
                found = same;
            }
        }
        return found;
    }

    private static FType pick(String name, Function<String, List<FType>> types) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String clean = name.trim();
        List<FType> found = types.apply(clean);
        if (found.isEmpty() && clean.contains(".")) {
            found = types.apply(Names.simple(clean));
        }
        return found.isEmpty() ? null : found.get(0);
    }

    /** Whether a method is a derived query: a repository method name and not annotated Query. */
    public static boolean derived(FMethod method) {
        if (method == null || method.name == null || "<init>".equals(method.name)) {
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
    public static List<Step> steps(
            FMethod method, FType entity, Function<String, List<FType>> types) {
        int by = byIndex(method.name);
        if (by < 0 || entity == null) {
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
                out.addAll(pathSteps(part, entity, types));
            }
        }
        if (!order.isEmpty()) {
            out.addAll(orderSteps(order, entity, types));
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

    private static List<Step> pathSteps(
            String token, FType root, Function<String, List<FType>> types) {
        List<Step> out = new ArrayList<>();
        FType cur = root;
        String left = token;
        while (!left.isEmpty() && cur != null) {
            if (!out.isEmpty() && startsOperator(left)) {
                break;
            }
            Match match = longest(cur, left);
            if (match == null) {
                break;
            }
            if (match.prop.member != null) {
                out.add(new Step(cur, match.prop.member));
            }
            left = left.substring(match.length);
            if (left.isEmpty() || startsOperator(left)) {
                break;
            }
            FType next = typeFor(match.prop, types);
            if (next == null) {
                break;
            }
            cur = next;
        }
        return out;
    }

    private static List<Step> orderSteps(
            String order, FType root, Function<String, List<FType>> types) {
        List<Step> out = new ArrayList<>();
        FType cur = root;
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
            if (match.prop.member != null) {
                out.add(new Step(cur, match.prop.member));
            }
            left = left.substring(match.length);
            if (left.isEmpty() || left.startsWith("Asc") || left.startsWith("Desc")) {
                continue;
            }
            FType next = typeFor(match.prop, types);
            if (next == null) {
                break;
            }
            cur = next;
        }
        return out;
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

    private record Prop(String name, FMember member, String type) {}

    private record Match(int length, Prop prop) {}

    private static Match longest(FType type, String token) {
        for (int n = token.length(); n >= 1; n--) {
            Prop p = property(type, token.substring(0, n));
            if (p != null) {
                return new Match(n, p);
            }
        }
        return null;
    }

    private static Prop property(FType type, String camel) {
        String name = decapitalize(camel);
        for (FMember m : type.members) {
            if (m.name().equalsIgnoreCase(name)) {
                return new Prop(m.name(), m, m.type());
            }
        }
        for (FMethod m : type.methods) {
            if (m.params.isEmpty()
                    && (m.name.equals("get" + camel) || m.name.equals("is" + camel))
                    && m.ret != null) {
                return new Prop(name, null, m.ret);
            }
            if (m.params.size() == 1 && m.name.equals("set" + camel)) {
                return new Prop(name, null, m.params.get(0));
            }
        }
        return null;
    }

    private static String decapitalize(String s) {
        if (s.isEmpty() || Character.isLowerCase(s.charAt(0))) {
            return s;
        }
        return Character.toLowerCase(s.charAt(0)) + s.substring(1);
    }

    private static FType typeFor(Prop prop, Function<String, List<FType>> types) {
        if (prop.type == null) {
            return null;
        }
        String written = prop.type;
        int bracket = written.indexOf('[');
        if (bracket >= 0) {
            written = written.substring(0, bracket);
        }
        int angle = written.indexOf('<');
        if (angle >= 0) {
            written = written.substring(0, angle);
        }
        return pick(written, types);
    }
}
