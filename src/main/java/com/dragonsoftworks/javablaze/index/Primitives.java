package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The primitive types: the class each is boxed in, and those a value of it widens to. */
final class Primitives {

    private Primitives() {}

    private static final Map<String, String> BOXES =
            Map.of(
                    "boolean", "Boolean",
                    "byte", "Byte",
                    "char", "Character",
                    "short", "Short",
                    "int", "Integer",
                    "long", "Long",
                    "float", "Float",
                    "double", "Double");

    private static final List<String> NUMBERS =
            List.of("byte", "short", "int", "long", "float", "double");

    /** The type of a constant of a box, as {@code Boolean.TRUE} or {@code Integer.MAX_VALUE}. */
    static @Nullable String constant(String name) {
        if ("Boolean.TRUE".equals(name) || "Boolean.FALSE".equals(name)) {
            return "Boolean";
        }
        for (Map.Entry<String, String> e : BOXES.entrySet()) {
            if (name.equals(e.getValue() + ".MAX_VALUE")
                    || name.equals(e.getValue() + ".MIN_VALUE")) {
                return e.getKey();
            }
        }
        return null;
    }

    static boolean is(String type) {
        return BOXES.containsKey(type);
    }

    /** The type as a type argument has it: a primitive in its box, nothing for {@code void}. */
    static @Nullable T boxed(T type) {
        String box = BOXES.get(type.simple());
        if (box != null) {
            return new T(box, null, List.of(), LibraryTypes.named("java.lang." + box));
        }
        return "void".equals(type.simple()) ? null : type;
    }

    /** The primitive a box holds; the name of any other type. */
    static String unboxed(T type) {
        String own = type.simple();
        String box = type.type() == null ? null : type.type().fqn;
        for (Map.Entry<String, String> e : BOXES.entrySet()) {
            if (("java.lang." + e.getValue()).equals(box)) {
                own = e.getKey();
            }
        }
        return own;
    }

    /** The primitive types a value of the type, primitive or a box, can be passed as. */
    static List<String> passedAs(T type) {
        String own = unboxed(type);
        if (!is(own)) {
            return List.of();
        }
        List<String> out = new ArrayList<>(List.of(own));
        int from = "char".equals(own) ? NUMBERS.indexOf("int") : NUMBERS.indexOf(own) + 1;
        if (!"boolean".equals(own)) {
            out.addAll(NUMBERS.subList(from, NUMBERS.size()));
        }
        return out;
    }
}
