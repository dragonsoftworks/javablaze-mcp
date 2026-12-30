package com.dragonsoftworks.javablaze.rules;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Which type argument of a generic type of Spring or Reactor each parameter of a lambda gets when
 * the lambda is passed to one of its methods.
 */
public final class JdkLambdas {

    private JdkLambdas() {}

    private static final int[] NONE = {};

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
                    "Flux", PUBLISHED);

    /**
     * The type-argument index each parameter of a lambda has when the lambda is argument {@code
     * arg} of {@code method} of the library type {@code type}; empty when the table does not say.
     */
    public static int[] argIndexes(String type, String method, int arg) {
        if (arg > 0 && PUBLISHERS.contains(type)) {
            // subscribe(value -> .., error -> ..): only the first argument gets an element
            return NONE;
        }
        return TABLE.getOrDefault(type, Map.of()).getOrDefault(method, NONE);
    }

    /** A method's result: a wrapper type over the parts, or the one part itself. */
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
                    Map.entry("Page", holding("List", 0, "getContent")),
                    Map.entry("Slice", holding("List", 0, "getContent")),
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
                    "Mono",
                            Map.of(
                                    "just", new Result("Mono", new int[] {0}),
                                    "justOrEmpty", new Result("Mono", new int[] {0})),
                    "Flux", Map.of("just", new Result("Flux", new int[] {0})));

    /** Whether a library type holds values of a type its bare name does not tell. */
    public static boolean holds(String type) {
        return PUBLISHERS.contains(type)
                || Set.of("Page", "Slice", "ResponseEntity", "ObjectProvider").contains(type);
    }

    /**
     * The generic type a mapping method gives back over what its lambda returned; empty when the
     * method does not map.
     */
    public static Optional<String> mappedInto(String type, String method) {
        boolean many = "flatMapMany".equals(method);
        return switch (type) {
            case "Mono" ->
                    Optional.of(many ? "Flux" : type)
                            .filter(t -> many || PUBLISHER_MAPPING.contains(method));
            case "Flux" -> Optional.of(type).filter(t -> PUBLISHER_MAPPING.contains(method));
            default -> Optional.empty();
        };
    }

    private static final Set<String> PUBLISHER_MAPPING =
            Set.of("map", "mapNotNull", "flatMap", "concatMap", "flatMapSequential", "switchMap");

    /** Whether a mapping method unwraps what its lambda returns. */
    public static boolean flattens(String method) {
        return !method.startsWith("map");
    }

    /** The type-argument source of a method's result on an instance of a JDK generic type. */
    public static Result result(String type, String method) {
        return RESULTS.getOrDefault(type, Map.of()).get(method);
    }

    /** The argument source of a static JDK generic method's result. */
    public static Result staticResult(String owner, String method) {
        return STATIC_RESULTS.getOrDefault(owner, Map.of()).get(method);
    }

    /**
     * What a for-each over a value of a JDK type hands out: the index of the type argument, or -1.
     */
    public static int element(String type) {
        return "Page".equals(type) || "Slice".equals(type) ? 0 : -1;
    }
}
