package com.dragonsoftworks.javablaze.rules;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which type argument of a generic type of the JDK, Spring or Reactor each parameter of a lambda
 * gets when the lambda is passed to one of its methods.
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

    private static final Set<String> PUBLISHERS = Set.of("Mono", "Flux");

    /** The publisher methods that hand their lambda one element. */
    private static final Map<String, int[]> PUBLISHED =
            Stream.of(
                            "map",
                            "mapNotNull",
                            "flatMap",
                            "flatMapMany",
                            "concatMap",
                            "flatMapSequential",
                            "switchMap",
                            "filter",
                            "filterWhen",
                            "doOnNext",
                            "doOnSuccess",
                            "delayUntil",
                            "subscribe",
                            "any",
                            "all",
                            "takeWhile",
                            "skipWhile")
                    .collect(Collectors.toMap(m -> m, m -> new int[] {0}));

    /** Method name to the type-argument index of each lambda parameter, per receiver family. */
    private static final Map<String, Map<String, int[]>> TABLE =
            Map.of(
                    "Mono", PUBLISHED,
                    "Flux", PUBLISHED,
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
                                    // its collector gets the elements as a lambda would
                                    Map.entry("collect", new int[] {0}),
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
     * The type-argument index each parameter of a lambda has when the lambda is argument {@code
     * arg} of {@code method} of the library type {@code type}; empty when the table does not say.
     */
    public static int[] argIndexes(String type, String method, int arg) {
        if (arg > 0 && (PUBLISHERS.contains(type) || "collect".equals(method))) {
            // subscribe(value -> .., error -> ..): only the first argument gets an element
            return NONE;
        }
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
                    Map.entry("Collector", new int[] {0}),
                    Map.entry("BiFunction", new int[] {0, 1}),
                    Map.entry("BiConsumer", new int[] {0, 1}),
                    Map.entry("BiPredicate", new int[] {0, 1}));

    /** The type-argument index of each value a JDK functional interface or a collector gets. */
    public static int[] functionalIndexes(String type) {
        return FUNCTIONAL.getOrDefault(type, NONE);
    }

    private static final Map<String, Integer> GIVEN_BACK =
            Map.of(
                    "Supplier", 0,
                    "Callable", 0,
                    "IntFunction", 0,
                    "LongFunction", 0,
                    "UnaryOperator", 0,
                    "BinaryOperator", 0,
                    "Function", 1,
                    "BiFunction", 2,
                    "Collector", 2);

    /** The type argument a JDK functional interface or a collector gives back, or -1. */
    public static int givenBack(String type) {
        return GIVEN_BACK.getOrDefault(type, -1);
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

    /** The publisher methods whose result is a publisher of the same elements. */
    private static final String[] SAME_ELEMENTS = {
        "filter",
        "filterWhen",
        "switchIfEmpty",
        "defaultIfEmpty",
        "doOnNext",
        "doOnSuccess",
        "doOnError",
        "doOnSubscribe",
        "doFinally",
        "delayUntil",
        "onErrorResume",
        "onErrorMap",
        "onErrorReturn",
        "retry",
        "retryWhen",
        "timeout",
        "cache",
        "contextWrite",
        "subscribeOn",
        "publishOn",
        "checkpoint",
        "log"
    };

    private static final Map<String, Map<String, Result>> RESULTS =
            Map.ofEntries(
                    Map.entry(
                            "collection",
                            merged(
                                    holding(
                                            null,
                                            0,
                                            "get",
                                            "getFirst",
                                            "getLast",
                                            "removeFirst",
                                            "removeLast",
                                            "first",
                                            "last",
                                            "poll",
                                            "pollFirst",
                                            "pollLast",
                                            "peek",
                                            "peekFirst",
                                            "peekLast",
                                            "pop",
                                            "element"),
                                    holding("Stream", 0, "stream", "parallelStream"),
                                    holding("Iterator", 0, "iterator"),
                                    holding("List", 0, "subList", "reversed"))),
                    Map.entry("Iterator", holding(null, 0, "next")),
                    Map.entry(
                            "Entry",
                            merged(holding(null, 0, "getKey"), holding(null, 1, "getValue"))),
                    Map.entry("Page", holding("List", 0, "getContent")),
                    Map.entry("Slice", holding("List", 0, "getContent")),
                    Map.entry("Future", holding(null, 0, "get", "resultNow", "join")),
                    Map.entry(
                            "map",
                            merged(
                                    holding(
                                            null,
                                            1,
                                            "get",
                                            "remove",
                                            "getOrDefault",
                                            "computeIfAbsent",
                                            "computeIfPresent",
                                            "compute",
                                            "merge",
                                            "put",
                                            "putIfAbsent"),
                                    holding("Collection", 1, "values"),
                                    holding("Set", 0, "keySet"))),
                    Map.entry(
                            "Optional",
                            merged(
                                    holding(null, 0, "get", "orElse", "orElseThrow", "orElseGet"),
                                    holding("Optional", 0, "filter", "or"),
                                    holding("Stream", 0, "stream"))),
                    Map.entry(
                            "Stream",
                            merged(
                                    holding(
                                            "Stream",
                                            0,
                                            "filter",
                                            "peek",
                                            "limit",
                                            "skip",
                                            "distinct",
                                            "sorted",
                                            "takeWhile",
                                            "dropWhile"),
                                    holding("Optional", 0, "findFirst", "findAny", "max", "min"),
                                    holding("List", 0, "toList"))),
                    Map.entry(
                            "Mono",
                            merged(
                                    holding("Mono", 0, SAME_ELEMENTS),
                                    holding("Flux", 0, "flux", "repeat"),
                                    holding(null, 0, "block"),
                                    holding("Optional", 0, "blockOptional"))),
                    Map.entry(
                            "Flux",
                            merged(
                                    holding("Flux", 0, SAME_ELEMENTS),
                                    holding("Flux", 0, "distinct", "sort", "take", "skip"),
                                    holding("Flux", 0, "takeWhile", "skipWhile"),
                                    holding("Mono", 0, "next", "last", "single", "elementAt"),
                                    holding(null, 0, "blockFirst", "blockLast"),
                                    holding("Stream", 0, "toStream"))),
                    Map.entry("Supplier", holding(null, 0, "get")),
                    Map.entry("Callable", holding(null, 0, "call")),
                    Map.entry(
                            "AtomicReference",
                            holding(null, 0, "get", "getAndSet", "updateAndGet", "getAndUpdate")),
                    Map.entry("ThreadLocal", holding(null, 0, "get")),
                    Map.entry("ResponseEntity", holding(null, 0, "getBody")),
                    Map.entry(
                            "ObjectProvider",
                            holding(null, 0, "getObject", "getIfAvailable", "getIfUnique")),
                    Map.entry(
                            "ArgumentCaptor",
                            merged(
                                    holding(null, 0, "getValue", "capture"),
                                    holding("List", 0, "getAllValues"))));

    /** The methods that give back the type argument {@code from}, in {@code wrap} when named. */
    private static Map<String, Result> holding(String wrap, int from, String... methods) {
        return Arrays.stream(methods)
                .collect(Collectors.toMap(m -> m, m -> new Result(wrap, new int[] {from})));
    }

    @SafeVarargs
    private static Map<String, Result> merged(Map<String, Result>... parts) {
        Map<String, Result> out = new HashMap<>();
        Arrays.stream(parts).forEach(out::putAll);
        return Map.copyOf(out);
    }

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
                    "Mono",
                            Map.of(
                                    "just", new Result("Mono", new int[] {0}),
                                    "justOrEmpty", new Result("Mono", new int[] {0})),
                    "Flux", Map.of("just", new Result("Flux", new int[] {0})),
                    "Stream", Map.of("of", new Result("Stream", new int[] {0})));

    /**
     * How many leading arguments of a static factory get the elements its own result is made for:
     * the key of {@code comparing}, the key and value of {@code toMap}.
     */
    private static final Map<String, Map<String, Integer>> ELEMENT_ARGS =
            Map.of(
                    "Comparator",
                    Map.of(
                            "comparing", 1,
                            "comparingInt", 1,
                            "comparingLong", 1,
                            "comparingDouble", 1,
                            "nullsFirst", 1,
                            "nullsLast", 1),
                    "Collectors",
                    Map.ofEntries(
                            Map.entry("toMap", 2),
                            Map.entry("toUnmodifiableMap", 2),
                            Map.entry("toConcurrentMap", 2),
                            Map.entry("groupingBy", 3),
                            Map.entry("groupingByConcurrent", 3),
                            Map.entry("partitioningBy", 2),
                            Map.entry("filtering", 2),
                            Map.entry("mapping", 1),
                            Map.entry("flatMapping", 1),
                            Map.entry("collectingAndThen", 1),
                            Map.entry("reducing", 2),
                            Map.entry("minBy", 1),
                            Map.entry("maxBy", 1),
                            Map.entry("summingInt", 1),
                            Map.entry("summingLong", 1),
                            Map.entry("summingDouble", 1),
                            Map.entry("averagingInt", 1),
                            Map.entry("averagingLong", 1),
                            Map.entry("averagingDouble", 1)));

    /** Whether the argument of a static factory gets the elements the result is made for. */
    public static boolean takesElements(String owner, String method, int arg) {
        return arg < ELEMENT_ARGS.getOrDefault(owner, Map.of()).getOrDefault(method, 0);
    }

    /** Whether the second argument of a static factory gets what the first gives back. */
    public static boolean passesOn(String owner, String method) {
        return "Collectors".equals(owner)
                && ("mapping".equals(method) || "collectingAndThen".equals(method));
    }

    /**
     * What a static factory makes, by its name and argument count: E is the element it is made for,
     * and A, B and C are what its arguments give back.
     */
    private static final Map<String, String> MADE =
            Map.ofEntries(
                    Map.entry("Function.identity/0", "Function<E,E>"),
                    collector("toList/0", "List<E>"),
                    collector("toUnmodifiableList/0", "List<E>"),
                    collector("toSet/0", "Set<E>"),
                    collector("toUnmodifiableSet/0", "Set<E>"),
                    collector("toCollection/1", "A<E>"),
                    collector("toMap/2", "Map<A,B>"),
                    collector("toMap/3", "Map<A,B>"),
                    collector("toMap/4", "Map<A,B>"),
                    collector("toUnmodifiableMap/2", "Map<A,B>"),
                    collector("toUnmodifiableMap/3", "Map<A,B>"),
                    collector("toConcurrentMap/2", "Map<A,B>"),
                    collector("toConcurrentMap/3", "Map<A,B>"),
                    collector("groupingBy/1", "Map<A,List<E>>"),
                    collector("groupingBy/2", "Map<A,B>"),
                    collector("groupingBy/3", "Map<A,C>"),
                    collector("groupingByConcurrent/1", "Map<A,List<E>>"),
                    collector("groupingByConcurrent/2", "Map<A,B>"),
                    collector("partitioningBy/1", "Map<Boolean,List<E>>"),
                    collector("partitioningBy/2", "Map<Boolean,B>"),
                    collector("filtering/2", "B"),
                    collector("mapping/2", "B"),
                    collector("flatMapping/2", "B"),
                    collector("collectingAndThen/2", "B"),
                    collector("minBy/1", "Optional<E>"),
                    collector("maxBy/1", "Optional<E>"));

    private static Map.Entry<String, String> collector(String call, String result) {
        return Map.entry("Collectors." + call, "Collector<E,?," + result + ">");
    }

    /** The type a static factory makes, over E, A, B and C; empty when the table has none. */
    public static Optional<String> made(String owner, String method, int argc) {
        return Optional.ofNullable(MADE.get(owner + "." + method + "/" + argc));
    }

    private static final Set<String> ELEMENT_LAMBDAS =
            Stream.of("Stream", "collection", "Optional")
                    .flatMap(family -> TABLE.get(family).keySet().stream())
                    .collect(Collectors.toUnmodifiableSet());

    /** Whether a method of a stream, a collection or an optional hands its lambda what it holds. */
    public static boolean handsElements(String method) {
        return ELEMENT_LAMBDAS.contains(method);
    }

    /** Whether a JDK type holds values of a type its bare name does not tell. */
    public static boolean holds(String type) {
        return COLLECTIONS.contains(type)
                || MAPS.contains(type)
                || FUTURES.contains(type)
                || PUBLISHERS.contains(type)
                || Set.of(
                                "Object",
                                "Optional",
                                "Stream",
                                "Page",
                                "Slice",
                                "Supplier",
                                "Class",
                                "Entry",
                                "Iterator",
                                "ResponseEntity",
                                "AtomicReference",
                                "ThreadLocal",
                                "ObjectProvider")
                        .contains(type);
    }

    /**
     * The generic type a mapping method gives back over what its lambda returned; empty when the
     * method does not map.
     */
    public static Optional<String> mappedInto(String type, String method) {
        boolean many = "flatMapMany".equals(method);
        return switch (type) {
            case "Stream", "Optional" -> Optional.of(type).filter(t -> MAPPING.contains(method));
            case "Mono" ->
                    Optional.of(many ? "Flux" : type)
                            .filter(t -> many || PUBLISHER_MAPPING.contains(method));
            case "Flux" -> Optional.of(type).filter(t -> PUBLISHER_MAPPING.contains(method));
            default -> Optional.empty();
        };
    }

    private static final Set<String> MAPPING = Set.of("map", "flatMap");
    private static final Set<String> PUBLISHER_MAPPING =
            Set.of("map", "mapNotNull", "flatMap", "concatMap", "flatMapSequential", "switchMap");

    /** Whether a mapping method unwraps what its lambda returns. */
    public static boolean flattens(String method) {
        return !method.startsWith("map");
    }

    /** The type-argument source of a method's result on an instance of a JDK generic type. */
    public static Result result(String type, String method) {
        return RESULTS.getOrDefault(family(type), Map.of()).get(method);
    }

    /** The argument source of a static JDK generic method's result. */
    public static Result staticResult(String owner, String method) {
        return STATIC_RESULTS.getOrDefault(owner, Map.of()).get(method);
    }

    /**
     * What a for-each over a value of a JDK type hands out: the index of the type argument, or -1.
     */
    public static int element(String type) {
        return COLLECTIONS.contains(type) || "Page".equals(type) || "Slice".equals(type) ? 0 : -1;
    }

    private static String family(String type) {
        if (FUTURES.contains(type)) {
            return "Future";
        }
        return COLLECTIONS.contains(type) ? "collection" : MAPS.contains(type) ? "map" : type;
    }
}
