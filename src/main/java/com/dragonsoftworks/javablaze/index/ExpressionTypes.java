package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.Applied;
import com.dragonsoftworks.javablaze.model.TExpr.Array;
import com.dragonsoftworks.javablaze.model.TExpr.Binary;
import com.dragonsoftworks.javablaze.model.TExpr.CallOf;
import com.dragonsoftworks.javablaze.model.TExpr.Choice;
import com.dragonsoftworks.javablaze.model.TExpr.Component;
import com.dragonsoftworks.javablaze.model.TExpr.Diamond;
import com.dragonsoftworks.javablaze.model.TExpr.Element;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
import com.dragonsoftworks.javablaze.model.TExpr.IntConst;
import com.dragonsoftworks.javablaze.model.TExpr.LambdaParam;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.Named;
import com.dragonsoftworks.javablaze.model.TExpr.Nested;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TExpr.Super;
import com.dragonsoftworks.javablaze.model.TExpr.Taken;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.model.TExpr.Unary;
import com.dragonsoftworks.javablaze.model.TExpr.Unknown;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/** The static type of a written expression, as far as names reach. */
final class ExpressionTypes {

    private final SourceIndex index;
    private final TypeScope scope;
    private final WrittenTypes written;
    private final FieldTypes fields;
    private final TypeArguments arguments;
    private final CommonTypes common;
    private final LambdaTypes lambdas;
    private final Functional functional;
    private final CallResultTypes results;
    private final LibraryMethods methods;
    private final SiteResolver resolver;

    ExpressionTypes(
            SourceIndex index,
            TypeScope scope,
            WrittenTypes written,
            FieldTypes fields,
            TypeArguments arguments,
            SiteResolver resolver,
            Once.Depth depth) {
        this.index = Objects.requireNonNull(index);
        this.scope = Objects.requireNonNull(scope);
        this.written = Objects.requireNonNull(written);
        this.fields = Objects.requireNonNull(fields);
        this.arguments = Objects.requireNonNull(arguments);
        this.common = new CommonTypes(arguments);
        this.resolver = Objects.requireNonNull(resolver);
        LibraryResultTypes library = new LibraryResultTypes(this);
        this.functional = new Functional(arguments, written);
        CallVariables variables = new CallVariables(written, arguments, functional, this, depth);
        this.methods = new LibraryMethods(scope, written, arguments, functional, this, depth);
        this.lambdas =
                new LambdaTypes(written, functional, variables, methods, this, resolver, depth);
        this.results =
                new CallResultTypes(
                        written, variables, library, methods, arguments, depth, resolver);
    }

    private Optional<List<T>> specialType(TExpr e, Ctx ctx) {
        if (e instanceof Implicit) {
            return Optional.of(List.of(new T(ctx.type.simple, ctx.type)));
        }
        if (e instanceof This t) {
            FType of = t.qualifier() == null ? ctx.type : enclosingThis(t.qualifier(), ctx);
            return Optional.of(of == null ? List.of() : List.of(new T(of.simple, of)));
        }
        if (e instanceof Super s) {
            return Optional.of(superTypes(s.qualifier(), ctx));
        }
        return e instanceof IntConst ? Optional.of(primitive("int")) : Optional.empty();
    }

    /** Static type of an expression; empty = unknown. */
    List<T> typeOf(TExpr e, Ctx ctx) {
        return CommonTypes.parts(unsplit(e, ctx));
    }

    /** As {@link #typeOf}, with {@code A & B} still one type. */
    private List<T> unsplit(TExpr e, Ctx ctx) {
        Optional<List<T>> special = specialType(e, ctx);
        if (special.isPresent()) {
            return special.orElseThrow();
        }
        return switch (e) {
            case Named n -> written.resolveName(n.simple(), ctx);
            case Applied a -> written.declared(a.simple(), a.args(), ctx, Substitution.NONE);
            case LambdaParam p -> lambdas.handed(p.wanted(), p.param(), ctx);
            case Taken t -> lambdas.taken(t);
            case Name n -> nameType(n.id(), n.pos(), ctx);
            case QName q -> qualifiedType(q, ctx);
            case FieldOf f -> fields.fieldOf(typeOf(f.recv(), ctx), f.field());
            case Nested n -> fields.nested(typeOf(n.outer(), ctx), n.name(), n.args(), ctx);
            case CallOf c -> results.callResultType(c.site());
            case Diamond d -> results.built(d.site(), typeOf(d.site().recv, ctx));
            case Element el -> elementOf(typeOf(el.array(), ctx));
            case Component c -> fields.component(typeOf(c.of(), ctx), c.index());
            case Array a -> List.of(WrittenTypes.arrayOf(typeOf(a.elem(), ctx)));
            case Choice x -> choice(x, ctx);
            case Unary u -> unary(u, ctx);
            case Binary b -> binary(b, ctx);
            default -> List.of();
        };
    }

    /**
     * The types the functional interface expected at a reference hands each parameter; empty when
     * the interface or its arity is unknown.
     */
    Optional<List<List<T>>> functionalParams(TExpr wanted, Ctx ctx) {
        List<T> types = typeOf(wanted, ctx);
        if (types.size() != 1) {
            return Optional.empty();
        }
        FMethod method = functional.method(types.get(0).type());
        if (method == null) {
            return Optional.empty();
        }
        List<List<T>> out = new ArrayList<>();
        for (int i = 0; i < method.params.size(); i++) {
            out.add(CommonTypes.parts(lambdas.handed(wanted, i, ctx)));
        }
        return Optional.of(out);
    }

    /** How this index reads a lambda against the parameters that may take it. */
    LambdaFit lambdaFit() {
        return new LambdaFit(arguments, functional, this);
    }

    private static boolean numeric(String type) {
        return Primitives.is(type) && !"boolean".equals(type);
    }

    private static List<T> primitive(String name) {
        return List.of(new T(name, null));
    }

    /** The one type an expression has, or null when it has none or several. */
    private T one(TExpr e, Ctx ctx) {
        List<T> types = typeOf(e, ctx);
        return types.size() == 1 ? types.get(0) : null;
    }

    /** Unary numeric promotion: byte, short and char become int; the rest stand. */
    private List<T> unary(Unary u, Ctx ctx) {
        String op = u.op();
        if ("!".equals(op)) {
            return primitive("boolean");
        }
        T operand = one(u.operand(), ctx);
        String own = operand == null ? "" : Primitives.unboxed(operand);
        if (!numeric(own)) {
            return List.of();
        }
        if ("~".equals(op)) {
            return primitive("long".equals(own) ? "long" : "int");
        }
        return primitive(
                switch (own) {
                    case "byte", "short", "char" -> "int";
                    default -> own;
                });
    }

    /** A binary expression's own: string concatenation, comparisons or numeric promotion. */
    private List<T> binary(Binary b, Ctx ctx) {
        String op = b.op();
        T left = one(b.left(), ctx);
        T right = one(b.right(), ctx);
        if (concatenates(op, left, right)) {
            return written.resolveName("String", ctx);
        }
        if (left == null || right == null) {
            return List.of();
        }
        String l = Primitives.unboxed(left);
        String r = Primitives.unboxed(right);
        if (booleanBitwise(op, l, r)) {
            return primitive("boolean");
        }
        if (shift(op)) {
            return shifted(l);
        }
        return numeric(l) && numeric(r) ? promoted(l, r) : List.of();
    }

    private static boolean concatenates(String op, T left, T right) {
        return "+".equals(op) && (isString(left) || isString(right));
    }

    private static boolean isString(T t) {
        return t != null && "String".equals(t.simple());
    }

    private static boolean booleanBitwise(String op, String l, String r) {
        return ("&".equals(op) || "|".equals(op) || "^".equals(op))
                && "boolean".equals(l)
                && "boolean".equals(r);
    }

    private static boolean shift(String op) {
        return "<<".equals(op) || ">>".equals(op) || ">>>".equals(op);
    }

    private List<T> shifted(String l) {
        if (!numeric(l)) {
            return List.of();
        }
        return primitive(
                switch (l) {
                    case "byte", "short", "char" -> "int";
                    default -> l;
                });
    }

    /** Binary numeric promotion: the wider of the two, at least int. */
    private static List<T> promoted(String l, String r) {
        if ("double".equals(l) || "double".equals(r)) {
            return primitive("double");
        }
        if ("float".equals(l) || "float".equals(r)) {
            return primitive("float");
        }
        if ("long".equals(l) || "long".equals(r)) {
            return primitive("long");
        }
        return primitive("int");
    }

    /** The enclosing type a qualified {@code X.this} names; null when none matches. */
    private static FType enclosingThis(String qualifier, Ctx ctx) {
        String simple = qualifier.substring(qualifier.lastIndexOf('.') + 1);
        for (FType of = ctx.type; of != null; of = of.outer) {
            if (of.simple.equals(simple)) {
                return of;
            }
        }
        return null;
    }

    /** The supertypes of the class, or of the enclosing class X; else the interface X itself. */
    private List<T> superTypes(String qualifier, Ctx ctx) {
        FType of = ctx.type;
        if (qualifier != null) {
            String simple = qualifier.substring(qualifier.lastIndexOf('.') + 1);
            while (of != null && (of.isInterface || !of.simple.equals(simple))) {
                of = of.outer;
            }
            if (of == null) {
                return written.resolveName(qualifier, ctx);
            }
        }
        return arguments.supertypes(new T(of.simple, of));
    }

    /** The type of a choice: JLS numeric promotion, constant narrowing, boxing and lub. */
    private List<T> choice(Choice x, Ctx ctx) {
        List<TExpr> options = x.options();
        if (options.isEmpty()) {
            return List.of();
        }
        Val acc = branch(options.get(0), x.narrows(), ctx);
        if (acc == null) {
            return List.of();
        }
        for (int i = 1; i < options.size(); i++) {
            Val next = branch(options.get(i), x.narrows(), ctx);
            if (next == null) {
                return List.of();
            }
            acc = combine(acc, next);
            if (acc == null) {
                return List.of();
            }
        }
        return acc.nul() ? List.of() : acc.types();
    }

    private record Val(List<T> types, boolean nul, boolean intConst, long min, long max) {}

    private static Val nullVal() {
        return new Val(List.of(), true, false, 0, 0);
    }

    private static Val single(T type) {
        return new Val(List.of(type), false, false, 0, 0);
    }

    private static Val primitiveVal(String name) {
        return single(new T(name, null));
    }

    private Val branch(TExpr e, boolean narrows, Ctx ctx) {
        if (e instanceof TExpr.Null) {
            return nullVal();
        }
        List<T> types = typeOf(e, ctx);
        if (types.isEmpty()) {
            return null;
        }
        Long value = narrows ? intConstant(e) : null;
        if (value != null && types.size() == 1 && "int".equals(types.get(0).simple())) {
            return new Val(types, false, true, value, value);
        }
        return new Val(types, false, false, 0, 0);
    }

    private Val combine(Val a, Val b) {
        if (a.nul()) {
            return b.nul() ? nullVal() : againstNull(b);
        }
        if (b.nul()) {
            return againstNull(a);
        }
        if (a.types().size() != 1 || b.types().size() != 1) {
            return references(a.types(), b.types());
        }
        T ta = a.types().get(0);
        T tb = b.types().get(0);
        if (ta.equals(tb)) {
            return same(a, b, ta);
        }
        String pa = numericType(ta);
        String pb = numericType(tb);
        if (pa != null && pb != null) {
            return numeric(a, b, ta, tb, pa, pb);
        }
        if (isBoolean(ta) && isBoolean(tb)) {
            return primitiveVal("boolean");
        }
        return references(List.of(boxed(ta)), List.of(boxed(tb)));
    }

    private Val same(Val a, Val b, T type) {
        if (a.intConst() && b.intConst() && "int".equals(type.simple())) {
            return new Val(
                    a.types(), false, true, Math.min(a.min(), b.min()), Math.max(a.max(), b.max()));
        }
        return single(type);
    }

    private Val numeric(Val a, Val b, T ta, T tb, String pa, String pb) {
        if (pa.equals(pb) && (Primitives.is(ta.simple()) ^ Primitives.is(tb.simple()))) {
            return primitiveVal(pa);
        }
        if (("byte".equals(pa) && "short".equals(pb))
                || ("short".equals(pa) && "byte".equals(pb))) {
            return primitiveVal("short");
        }
        if (narrowable(pa) && b.intConst() && fits(b, pa)) {
            return primitiveVal(pa);
        }
        if (narrowable(pb) && a.intConst() && fits(a, pb)) {
            return primitiveVal(pb);
        }
        return primitiveVal(promoted(pa, pb).get(0).simple());
    }

    private Val references(List<T> left, List<T> right) {
        return new Val(common.of(left, right), false, false, 0, 0);
    }

    private Val againstNull(Val v) {
        if (v.types().size() == 1 && Primitives.is(v.types().get(0).simple())) {
            T boxed = Primitives.boxed(v.types().get(0));
            return boxed == null ? nullVal() : single(boxed);
        }
        return new Val(v.types(), false, false, 0, 0);
    }

    private static String numericType(T t) {
        String name = unboxedName(t);
        return name != null && !"boolean".equals(name) ? name : null;
    }

    private static boolean isBoolean(T t) {
        return "boolean".equals(unboxedName(t));
    }

    private static String unboxedName(T t) {
        if (Primitives.is(t.simple())) {
            return t.simple();
        }
        String name = Primitives.unboxed(t);
        return Primitives.is(name) && !name.equals(t.simple()) ? name : null;
    }

    private static boolean narrowable(String primitive) {
        return switch (primitive) {
            case "byte", "short", "char" -> true;
            default -> false;
        };
    }

    private static boolean fits(Val value, String primitive) {
        if (!value.intConst()) {
            return false;
        }
        long min = value.min();
        long max = value.max();
        return switch (primitive) {
            case "byte" -> min >= Byte.MIN_VALUE && max <= Byte.MAX_VALUE;
            case "short" -> min >= Short.MIN_VALUE && max <= Short.MAX_VALUE;
            case "char" -> min >= Character.MIN_VALUE && max <= Character.MAX_VALUE;
            default -> false;
        };
    }

    private static T boxed(T t) {
        if (!Primitives.is(t.simple())) {
            return t;
        }
        T box = Primitives.boxed(t);
        return box == null ? t : box;
    }

    private static Long intConstant(TExpr e) {
        if (e instanceof IntConst c) {
            return c.value();
        }
        if (e instanceof Unary u) {
            return unaryConstant(u);
        }
        if (e instanceof Binary b) {
            return binaryConstant(b);
        }
        return null;
    }

    private static Long unaryConstant(Unary u) {
        Long value = intConstant(u.operand());
        if (value == null) {
            return null;
        }
        int x = Math.toIntExact(value);
        return switch (u.op()) {
            case "+" -> Long.valueOf(x);
            case "-" -> Long.valueOf(-x);
            case "~" -> Long.valueOf(~x);
            default -> null;
        };
    }

    private static Long binaryConstant(Binary b) {
        Long left = intConstant(b.left());
        Long right = intConstant(b.right());
        if (left == null || right == null) {
            return null;
        }
        int x = Math.toIntExact(left);
        int y = Math.toIntExact(right);
        return switch (b.op()) {
            case "+" -> Long.valueOf(x + y);
            case "-" -> Long.valueOf(x - y);
            case "*" -> Long.valueOf(x * y);
            case "/" -> y == 0 ? null : Long.valueOf(x / y);
            case "%" -> y == 0 ? null : Long.valueOf(x % y);
            case "<<" -> Long.valueOf(x << y);
            case ">>" -> Long.valueOf(x >> y);
            case ">>>" -> Long.valueOf(x >>> y);
            case "&" -> Long.valueOf(x & y);
            case "|" -> Long.valueOf(x | y);
            case "^" -> Long.valueOf(x ^ y);
            default -> null;
        };
    }

    /** What an array or a collection holds. */
    private List<T> elementOf(List<T> of) {
        if (of.size() != 1) {
            return List.of();
        }
        T t = of.get(0);
        T held =
                WrittenTypes.ARRAY.equals(t.simple())
                        ? WrittenTypes.typeArg(t, 0)
                        : arguments.of(t, ITERABLE).of("T");
        return held == null ? List.of() : List.of(held);
    }

    private static final FType ITERABLE = LibraryTypes.named("java.lang.Iterable");

    /** Whether an expression before a dot is the name of a type, not a value. */
    boolean namesType(TExpr e, Ctx ctx) {
        if (e instanceof Named) {
            return true;
        }
        return switch (e) {
            case Name n -> startsUpper(n.id()) && !isValue(n.id(), n.pos(), ctx);
            case QName q ->
                    startsUpper(q.ids().get(q.ids().size() - 1))
                            && !isValue(q.ids().get(0), q.pos(), ctx)
                            && written.namesType(String.join(".", q.ids()), ctx);
            default -> false;
        };
    }

    private boolean isValue(String id, int pos, Ctx ctx) {
        return LocalScopes.is(ctx, id, pos)
                || fields.fieldOwner(id, ctx) != null
                || imported(id, ctx).isPresent();
    }

    private static boolean startsUpper(String id) {
        return !id.isEmpty() && Character.isUpperCase(id.charAt(0));
    }

    /** Whether {@code Type::name} names a method of an instance of the type. */
    boolean namesInstanceMethod(Site ref) {
        List<FMethod> named = resolver.resolve(ref).candidates();
        List<FMethod> called = named.isEmpty() ? methods.called(ref) : named;
        return !called.isEmpty() && called.stream().noneMatch(m -> m.isStatic);
    }

    private List<T> qualifiedType(QName q, Ctx ctx) {
        List<T> cur = nameType(q.ids().get(0), q.pos(), ctx);
        int i = 1;
        if (cur.isEmpty()) {
            // package-qualified type: longest dotted prefix that is a type
            for (int k = q.ids().size(); k > 1 && cur.isEmpty(); k--) {
                String name = String.join(".", q.ids().subList(0, k));
                FType t = index.type(name, ctx.file);
                if (t != null) {
                    cur = List.of(new T(t.simple, t));
                    i = k;
                } else if (LibraryTypes.named(name) != null) {
                    cur = written.resolveName(name, ctx);
                    i = k;
                }
            }
        }
        if (q.ids().size() == 2 && outsideConstant(q, ctx)) {
            return List.of(WrittenTypes.OUTSIDE_CONSTANT);
        }
        for (; i < q.ids().size() && !cur.isEmpty(); i++) {
            cur = fields.fieldOf(cur, q.ids().get(i));
        }
        // a nested or fully written library type: Map.Entry
        return cur.isEmpty() && namesType(q, ctx)
                ? written.resolveName(String.join(".", q.ids()), ctx)
                : cur;
    }

    /** Whether {@code Type.NAME} is a constant of a type outside the project that is not known. */
    private boolean outsideConstant(QName q, Ctx ctx) {
        String owner = q.ids().get(0);
        String full = ctx.file.single.get(owner);
        return full != null
                && constantName(q.ids().get(1))
                && !isValue(owner, q.pos(), ctx)
                && LibraryTypes.named(full) == null
                && scope.foreign(full, ctx.file);
    }

    private static boolean constantName(String id) {
        return id.equals(id.toUpperCase(Locale.ROOT));
    }

    private List<T> nameType(String id, int pos, Ctx ctx) {
        for (Ctx c = ctx; c != null; c = c.enclosing) {
            Optional<List<T>> found = inContext(c, id, pos);
            if (found.isPresent()) {
                return found.orElseThrow();
            }
        }
        return imported(id, ctx)
                .orElseGet(() -> startsUpper(id) ? written.resolveName(id, ctx) : List.of());
    }

    /**
     * The type of the field a static import brings under that name, none when it is not known;
     * empty when the imports bring no such field.
     */
    Optional<List<T>> imported(String id, Ctx ctx) {
        Optional<List<T>> known =
                Stream.concat(
                                scope.staticOwnersOf(id, ctx).stream().map(o -> new T(o.simple, o)),
                                scope.libraryOwnersOf(id, ctx.file).stream()
                                        .map(o -> new T(o.simple, null, List.of(), o)))
                        .flatMap(o -> fields.fieldTypeIn(o, id).stream())
                        .findFirst();
        if (known.isPresent() || written.namesType(id, ctx)) {
            return known;
        }
        Set<String> single = ctx.file.staticSingles.getOrDefault(id, Set.of());
        if (!single.isEmpty()) {
            boolean outside = single.stream().allMatch(o -> scope.foreign(o, ctx.file));
            return Optional.of(
                    outside && constantName(id)
                            ? List.of(WrittenTypes.OUTSIDE_CONSTANT)
                            : List.of());
        }
        // one of the types imported on demand that are not known may have it
        boolean demanded =
                ctx.file.staticDemand.stream()
                        .anyMatch(o ->
                                index.type(o, ctx.file) == null && LibraryTypes.named(o) == null);
        return demanded && startsUpper(id) && constantName(id)
                ? Optional.of(List.of())
                : Optional.empty();
    }

    private Optional<List<T>> inContext(Ctx c, String id, int pos) {
        TExpr local = c.localAt(id, pos);
        if (local != null) {
            // a local is typed from its written type or, for `var`, from its initializer
            return Optional.of(local instanceof Unknown ? List.of() : typeOf(local, c));
        }
        return c.type == null
                ? Optional.empty()
                : fields.fieldTypeIn(new T(c.type.simple, c.type), id);
    }

    /** The source types a site's receiver is statically typed as (exact declared types only). */
    List<FType> receiverTypes(Site s) {
        List<FType> out = new ArrayList<>();
        for (T t : typeOf(s.recv, s.ctx)) {
            if (t.decl() != null) {
                out.add(t.decl());
            }
        }
        return out;
    }
}
