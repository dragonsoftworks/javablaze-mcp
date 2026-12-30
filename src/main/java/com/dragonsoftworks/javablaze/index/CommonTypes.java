package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.FType;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;

/**
 * What two types have in common, as Java's least upper bound: the nearest shared supertypes, each
 * with type arguments that are in turn what both sides' arguments have in common. An argument that
 * is several types at once, {@code A & B}, is one type that {@link #parts} takes apart.
 */
final class CommonTypes {

    private static final String BOTH = "&";

    /** How deep arguments are compared: {@code Comparable<Comparable<...>>} has no end. */
    private static final int DEPTH = 3;

    private final TypeArguments arguments;

    CommonTypes(TypeArguments arguments) {
        this.arguments = Objects.requireNonNull(arguments);
    }

    /** The types that a type read from a type argument stands for, several for {@code A & B}. */
    static List<T> parts(List<T> types) {
        if (types.stream().noneMatch(CommonTypes::isBoth)) {
            return types;
        }
        return types.stream()
                .flatMap(t -> isBoth(t) ? t.args().stream() : List.of(t).stream())
                .toList();
    }

    private static boolean isBoth(@Nullable T t) {
        return t != null && BOTH.equals(t.simple());
    }

    /** The common types of two expressions, each given by the types it has all at once. */
    List<T> of(List<T> left, List<T> right) {
        return of(left, right, 0);
    }

    private List<T> of(List<T> left, List<T> right, int depth) {
        if (isArray(left) && isArray(right)) {
            T held = argument(left.get(0).args().get(0), right.get(0).args().get(0), depth);
            return held == null
                    ? List.of()
                    : List.of(new T(WrittenTypes.ARRAY, null, List.of(held)));
        }
        Map<FType, T> ours = lineages(left);
        Map<FType, T> theirs = lineages(right);
        ours.keySet().removeIf(type -> !theirs.containsKey(type));
        List<FType> shared = List.copyOf(ours.keySet());
        List<T> out = new ArrayList<>();
        for (FType type : shared) {
            // a supertype of another shared type adds nothing
            if (shared.stream().noneMatch(o -> o != type && arguments.reached(o).contains(type))) {
                out.add(merged(ours.get(type), theirs.get(type), depth));
            }
        }
        return out;
    }

    private static boolean isArray(List<T> types) {
        return types.size() == 1 && WrittenTypes.ARRAY.equals(types.get(0).simple());
    }

    /** Every type and supertype, nearest first. */
    private Map<FType, T> lineages(List<T> types) {
        Map<FType, T> out = new LinkedHashMap<>();
        Map<FType, T> seen = new IdentityHashMap<>();
        types.forEach(t ->
                arguments
                        .lineage(t)
                        .forEach(up -> {
                            if (seen.putIfAbsent(up.type(), up) == null) {
                                out.put(up.type(), up);
                            }
                        }));
        return out;
    }

    private T merged(T left, T right, int depth) {
        if (left.args().size() != right.args().size()) {
            return left.with(Collections.nCopies(left.args().size(), null));
        }
        return left.with(
                IntStream.range(0, left.args().size())
                        .mapToObj(i -> argument(left.args().get(i), right.args().get(i), depth))
                        .toList());
    }

    /** What two type arguments have in common; null when that is not known. */
    private @Nullable T argument(@Nullable T left, @Nullable T right, int depth) {
        if (left == null || right == null) {
            return null;
        }
        if (left.equals(right)) {
            return left;
        }
        if (depth >= DEPTH) {
            return null;
        }
        List<T> common = of(parts(List.of(left)), parts(List.of(right)), depth + 1);
        if (common.size() > 1) {
            return new T(BOTH, null, common);
        }
        return common.isEmpty() ? null : common.get(0);
    }
}
