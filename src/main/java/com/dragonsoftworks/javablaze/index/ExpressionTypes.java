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
import com.dragonsoftworks.javablaze.model.TExpr.Component;
import com.dragonsoftworks.javablaze.model.TExpr.Diamond;
import com.dragonsoftworks.javablaze.model.TExpr.Either;
import com.dragonsoftworks.javablaze.model.TExpr.Element;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Implicit;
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
import java.util.Objects;
import java.util.Optional;

/** The static type of a written expression, as far as names reach. */
final class ExpressionTypes {

    private final SourceIndex index;
    private final TypeScope scope;
    private final WrittenTypes written;
    private final FieldTypes fields;
    private final TypeArguments arguments;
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

    /** Static type of an expression; empty = unknown. */
    List<T> typeOf(TExpr e, Ctx ctx) {
        if (e instanceof Implicit) {
            return List.of(new T(ctx.type.simple, ctx.type));
        }
        if (e instanceof This t) {
            FType of = t.qualifier() == null ? ctx.type : enclosingThis(t.qualifier(), ctx);
            return of == null ? List.of() : List.of(new T(of.simple, of));
        }
        if (e instanceof Super s) {
            return superTypes(s.qualifier(), ctx);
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
            case Either x -> agreed(x, ctx);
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
            out.add(lambdas.handed(wanted, i, ctx));
        }
        return Optional.of(out);
    }

    /** The one abstract method of the functional interface a parameter names, else null. */
    FMethod functionalMethod(String param, Ctx ctx) {
        T type = arguments.paramType(param, ctx);
        return type == null || type.type() == null ? null : functional.method(type.type());
    }

    /** Whether a lambda's result gives back a value; null when its type is not known. */
    Boolean givesValue(TExpr result, Ctx ctx) {
        if (result == null || (result instanceof Named n && "void".equals(n.simple()))) {
            return false;
        }
        if (result instanceof Unknown) {
            return null;
        }
        List<T> types = typeOf(result, ctx);
        if (types.size() != 1) {
            return null;
        }
        String simple = types.get(0).simple();
        if ("void".equals(simple)) {
            return false;
        }
        return simple.isEmpty() || "?".equals(simple) ? null : true;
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

    /** The types both sides of a choice have, else none. */
    private List<T> agreed(Either x, Ctx ctx) {
        List<T> a = typeOf(x.a(), ctx);
        List<T> b = typeOf(x.b(), ctx);
        if (a.equals(b)) {
            return a;
        }
        if (a.size() != 1 || b.size() != 1) {
            return List.of();
        }
        List<T> left = arguments.lineage(a.get(0)).toList();
        List<T> right = arguments.lineage(b.get(0)).toList();
        List<T> common = new ArrayList<>();
        for (T t : left) {
            if (right.stream().anyMatch(u -> u.simple().equals(t.simple()))) {
                common.add(t);
            }
        }
        return common;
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
                || ctx.file.staticMembers.containsKey(id);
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
            // package-qualified type: longest dotted prefix that is a source type
            for (int k = q.ids().size(); k > 1 && cur.isEmpty(); k--) {
                FType t = index.type(String.join(".", q.ids().subList(0, k)), ctx.file);
                if (t != null) {
                    cur = List.of(new T(t.simple, t));
                    i = k;
                }
            }
        }
        for (; i < q.ids().size() && !cur.isEmpty(); i++) {
            cur = fields.fieldOf(cur, q.ids().get(i));
        }
        // a nested or fully written library type: Map.Entry
        return cur.isEmpty() && namesType(q, ctx)
                ? written.resolveName(String.join(".", q.ids()), ctx)
                : cur;
    }

    private List<T> nameType(String id, int pos, Ctx ctx) {
        for (Ctx c = ctx; c != null; c = c.enclosing) {
            Optional<List<T>> found = inContext(c, id, pos);
            if (found.isPresent()) {
                return found.orElseThrow();
            }
        }
        for (FType o : scope.staticOwnersOf(id, ctx)) {
            Optional<List<T>> f = fields.fieldTypeIn(new T(o.simple, o), id);
            if (f.isPresent()) {
                return f.orElseThrow();
            }
        }
        if (!id.isEmpty() && Character.isUpperCase(id.charAt(0))) {
            return written.resolveName(id, ctx);
        }
        return List.of();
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
