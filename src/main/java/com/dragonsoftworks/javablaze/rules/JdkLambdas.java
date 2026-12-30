package com.dragonsoftworks.javablaze.rules;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which type argument of a JDK generic type each parameter of a lambda gets when the lambda is
 * passed to one of its methods.
 */
public final class JdkLambdas {

    private JdkLambdas() {}

    private static final int[] NONE = {};

    private static final Set<String> COLLECTIONS =
            Set.of(
                    "Collection",
                    "List",
                    "ArrayList",
                    "LinkedList",
                    "Set",
                    "HashSet",
                    "LinkedHashSet",
                    "TreeSet",
                    "SortedSet",
                    "Iterable",
                    "Queue",
                    "Deque",
                    "ArrayDeque");

    private static final Set<String> FUTURES = Set.of("Future", "CompletableFuture");

    private static final Set<String> MAPS =
            Set.of(
                    "Map",
                    "HashMap",
                    "LinkedHashMap",
                    "TreeMap",
                    "SortedMap",
                    "ConcurrentMap",
                    "ConcurrentHashMap");

    /** Method name to the type-argument index of each lambda parameter, per receiver family. */
    private static final Map<String, Map<String, int[]>> TABLE =
            Map.of(
                    "collection",
                            Map.of(
                                    "forEach", new int[] {0},
                                    "removeIf", new int[] {0},
                                    "replaceAll", new int[] {0},
                                    "sort", new int[] {0, 0}),
                    "map",
                            Map.of(
                                    "forEach", new int[] {0, 1},
                                    "computeIfAbsent", new int[] {0},
                                    "computeIfPresent", new int[] {0, 1},
                                    "compute", new int[] {0, 1},
                                    "replaceAll", new int[] {0, 1}),
                    "Optional",
                            Map.of(
                                    "map", new int[] {0},
                                    "flatMap", new int[] {0},
                                    "filter", new int[] {0},
                                    "ifPresent", new int[] {0},
                                    "ifPresentOrElse", new int[] {0}),
                    "Stream",
                            Map.ofEntries(
                                    Map.entry("filter", new int[] {0}),
                                    Map.entry("map", new int[] {0}),
                                    Map.entry("flatMap", new int[] {0}),
                                    Map.entry("forEach", new int[] {0}),
                                    Map.entry("forEachOrdered", new int[] {0}),
                                    Map.entry("peek", new int[] {0}),
                                    Map.entry("anyMatch", new int[] {0}),
                                    Map.entry("allMatch", new int[] {0}),
                                    Map.entry("noneMatch", new int[] {0}),
                                    Map.entry("mapToInt", new int[] {0}),
                                    Map.entry("mapToLong", new int[] {0}),
                                    Map.entry("mapToDouble", new int[] {0}),
                                    Map.entry("mapToObj", new int[] {0}),
                                    Map.entry("sorted", new int[] {0, 0}),
                                    Map.entry("max", new int[] {0, 0}),
                                    Map.entry("min", new int[] {0, 0}),
                                    Map.entry("takeWhile", new int[] {0}),
                                    Map.entry("dropWhile", new int[] {0})));

    /**
     * The type-argument index each lambda parameter has when passed to {@code method} of the JDK
     * type {@code type}; empty when the table does not say.
     */
    public static int[] argIndexes(String type, String method) {
        String family = family(type);
        return TABLE.getOrDefault(family, Map.of()).getOrDefault(method, NONE);
    }

    private static final Map<String, int[]> FUNCTIONAL =
            Map.ofEntries(
                    Map.entry("Function", new int[] {0}),
                    Map.entry("Consumer", new int[] {0}),
                    Map.entry("Predicate", new int[] {0}),
                    Map.entry("UnaryOperator", new int[] {0}),
                    Map.entry("ToIntFunction", new int[] {0}),
                    Map.entry("ToLongFunction", new int[] {0}),
                    Map.entry("BinaryOperator", new int[] {0, 0}),
                    Map.entry("Comparator", new int[] {0, 0}),
                    Map.entry("BiFunction", new int[] {0, 1}),
                    Map.entry("BiConsumer", new int[] {0, 1}),
                    Map.entry("BiPredicate", new int[] {0, 1}));

    /** The type-argument index each parameter of a lambda of the JDK interface has. */
    public static int[] functionalIndexes(String type) {
        return FUNCTIONAL.getOrDefault(type, NONE);
    }

    /** The supertypes a library type's own name tells: an exception or a stream class. */
    public static List<String> namedSupertypes(String type) {
        if (type.endsWith("Exception") || type.endsWith("Error")) {
            return List.of("Exception", "RuntimeException", "Throwable");
        }
        return type.endsWith("InputStream") ? List.of("InputStream") : List.of();
    }

    /** A JDK method's result: a wrapper type over the parts, or the one part itself. */
    public record Result(String wrap, int[] from) {}

    private static final Map<String, Map<String, Result>> RESULTS =
            Map.of(
                    "collection",
                            Map.of(
                                    "stream", new Result("Stream", new int[] {0}),
                                    "parallelStream", new Result("Stream", new int[] {0}),
                                    "iterator", new Result("Iterator", new int[] {0}),
                                    "subList", new Result("List", new int[] {0}),
                                    "reversed", new Result("List", new int[] {0}),
                                    "removeFirst", new Result(null, new int[] {0}),
                                    "removeLast", new Result(null, new int[] {0}),
                                    "get", new Result(null, new int[] {0}),
                                    "getFirst", new Result(null, new int[] {0}),
                                    "getLast", new Result(null, new int[] {0})),
                    "Iterator", Map.of("next", new Result(null, new int[] {0})),
                    "Entry",
                            Map.of(
                                    "getKey", new Result(null, new int[] {0}),
                                    "getValue", new Result(null, new int[] {1})),
                    "Page", Map.of("getContent", new Result("List", new int[] {0})),
                    "Slice", Map.of("getContent", new Result("List", new int[] {0})),
                    "Future",
                            Map.of(
                                    "get", new Result(null, new int[] {0}),
                                    "resultNow", new Result(null, new int[] {0}),
                                    "join", new Result(null, new int[] {0})),
                    "map",
                            Map.of(
                                    "get", new Result(null, new int[] {1}),
                                    "remove", new Result(null, new int[] {1}),
                                    "values", new Result("Collection", new int[] {1}),
                                    "keySet", new Result("Set", new int[] {0}),
                                    "getOrDefault", new Result(null, new int[] {1})),
                    "Optional",
                            Map.ofEntries(
                                    Map.entry("get", new Result(null, new int[] {0})),
                                    Map.entry("orElse", new Result(null, new int[] {0})),
                                    Map.entry("orElseThrow", new Result(null, new int[] {0})),
                                    Map.entry("orElseGet", new Result(null, new int[] {0}))),
                    "Stream",
                            Map.ofEntries(
                                    Map.entry("filter", new Result("Stream", new int[] {0})),
                                    Map.entry("peek", new Result("Stream", new int[] {0})),
                                    Map.entry("limit", new Result("Stream", new int[] {0})),
                                    Map.entry("skip", new Result("Stream", new int[] {0})),
                                    Map.entry("distinct", new Result("Stream", new int[] {0})),
                                    Map.entry("sorted", new Result("Stream", new int[] {0})),
                                    Map.entry("takeWhile", new Result("Stream", new int[] {0})),
                                    Map.entry("dropWhile", new Result("Stream", new int[] {0})),
                                    Map.entry("findFirst", new Result("Optional", new int[] {0})),
                                    Map.entry("max", new Result("Optional", new int[] {0})),
                                    Map.entry("min", new Result("Optional", new int[] {0})),
                                    Map.entry("findAny", new Result("Optional", new int[] {0})),
                                    Map.entry("toList", new Result("List", new int[] {0}))));

    private static final Map<String, Map<String, Result>> STATIC_RESULTS =
            Map.of(
                    "Objects",
                            Map.of(
                                    "requireNonNull", new Result(null, new int[] {0}),
                                    "requireNonNullElse", new Result(null, new int[] {0})),
                    "List",
                            Map.of(
                                    "of", new Result("List", new int[] {0}),
                                    "copyOf", new Result("List", new int[] {0})),
                    "Set", Map.of("of", new Result("Set", new int[] {0})),
                    "Optional",
                            Map.of(
                                    "of", new Result("Optional", new int[] {0}),
                                    "ofNullable", new Result("Optional", new int[] {0})),
                    "Stream", Map.of("of", new Result("Stream", new int[] {0})));

    private static final Set<String> ELEMENT_LAMBDAS =
            Set.of("map", "filter", "forEach", "anyMatch", "allMatch", "noneMatch", "flatMap", "mapToInt",
                    "mapToLong", "peek", "ifPresent", "removeIf");

    /** Whether a method of a stream, a collection or an optional hands its lambda what it holds. */
    public static boolean handsElements(String method) {
        return ELEMENT_LAMBDAS.contains(method);
    }

    /** Whether a JDK type holds values of a type its bare name does not tell. */
    public static boolean holds(String type) {
        return COLLECTIONS.contains(type)
                || MAPS.contains(type)
                || FUTURES.contains(type)
                || Set.of("Object", "Optional", "Stream", "Page", "Slice", "Supplier", "Class", "Entry", "Iterator",
                                "ResponseEntity", "AtomicReference", "ThreadLocal", "ObjectProvider")
                        .contains(type);
    }

    /** The type-argument source of a method's result on an instance of a JDK generic type. */
    public static Result result(String type, String method) {
        return RESULTS.getOrDefault(family(type), Map.of()).get(method);
    }

    /** The argument source of a static JDK generic method's result. */
    public static Result staticResult(String owner, String method) {
        return STATIC_RESULTS.getOrDefault(owner, Map.of()).get(method);
    }

    /** What a for-each over a value of a JDK type hands out: the index of the type argument, or -1. */
    public static int element(String type) {
        return COLLECTIONS.contains(type) || type.equals("Page") || type.equals("Slice") ? 0 : -1;
    }

    private static String family(String type) {
        if (FUTURES.contains(type)) {
            return "Future";
        }
        return COLLECTIONS.contains(type) ? "collection" : MAPS.contains(type) ? "map" : type;
    }
}
