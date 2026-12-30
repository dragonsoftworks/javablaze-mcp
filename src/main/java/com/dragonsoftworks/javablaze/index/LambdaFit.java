package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.TExpr.Function;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;

import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/** Which parameter types a lambda or a method reference may be passed as, and the nearer of two. */
final class LambdaFit {

    private final TypeArguments arguments;
    private final Functional functional;
    private final ExpressionTypes values;

    LambdaFit(TypeArguments arguments, Functional functional, ExpressionTypes values) {
        this.arguments = Objects.requireNonNull(arguments);
        this.functional = Objects.requireNonNull(functional);
        this.values = Objects.requireNonNull(values);
    }

    /**
     * A lambda or a reference as an argument. {@code value}: whether what it calls gives something
     * back; null when unknown, and for untyped parameters, whose types the choice only tells.
     */
    record Shape(Function written, @Nullable Boolean value) {

        /** Java looks into it to choose an overload. */
        boolean decides() {
            return written.params() == null
                    ? value != null
                    : !written.params().contains(new Unknown());
        }
    }

    Shape shape(Function f, Ctx ctx) {
        boolean untyped = f.params() != null && f.params().contains(new Unknown());
        return new Shape(f, untyped ? null : value(f, ctx));
    }

    private @Nullable Boolean value(Function f, Ctx ctx) {
        return switch (f.gives()) {
            case NOTHING -> false;
            case VALUE -> true;
            case EITHER -> {
                List<T> types = values.typeOf(f.result(), ctx);
                String simple = types.size() == 1 ? types.get(0).simple() : "";
                yield simple.isEmpty() || "?".equals(simple) ? null : !"void".equals(simple);
            }
        };
    }

    /** Whether a parameter written {@code param}, no type variable, may take it. */
    boolean fits(Shape shape, String param, Ctx ctx) {
        if (Primitives.is(param) || param.endsWith(WrittenTypes.ARRAY) || "Object".equals(param)) {
            return false;
        }
        T type = arguments.paramType(param, ctx);
        if (type == null || type.type() == null) {
            // a library type that is not known may be an interface
            return true;
        }
        FMethod wanted = functional.method(type.type());
        if (wanted == null || !Functional.takes(wanted, shape.written())) {
            return false;
        }
        return "void".equals(wanted.ret) || !Boolean.FALSE.equals(shape.value());
    }

    /** Of two interfaces that may take it, the one that gives something back is nearer. */
    boolean nearer(Shape shape, String one, Ctx oneCtx, String other, Ctx otherCtx) {
        FMethod a = method(one, oneCtx);
        FMethod b = method(other, otherCtx);
        return shape.decides()
                && a != null
                && b != null
                && !"void".equals(a.ret)
                && "void".equals(b.ret);
    }

    private @Nullable FMethod method(String param, Ctx ctx) {
        T type = arguments.paramType(param, ctx);
        return type == null ? null : functional.method(type.type());
    }
}
