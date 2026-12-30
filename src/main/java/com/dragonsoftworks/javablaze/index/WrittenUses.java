package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.rules.spring.SpringRules;
import com.dragonsoftworks.javablaze.rules.support.AnnotationText;
import com.dragonsoftworks.javablaze.rules.support.Names;

import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.ClassLiteralAccess;
import org.eclipse.jdt.internal.compiler.ast.Expression;
import org.eclipse.jdt.internal.compiler.ast.MemberValuePair;
import org.eclipse.jdt.internal.compiler.ast.MessageSend;
import org.eclipse.jdt.internal.compiler.ast.TextBlock;
import org.eclipse.jdt.internal.compiler.ast.TrueLiteral;
import org.eclipse.jdt.internal.compiler.ast.TypeReference;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The uses written inside strings. A file's strings are kept as they are read; once every type is
 * known they become the same sites, member uses and type uses that code gives.
 */
final class WrittenUses {

    /** What a kept string says. */
    enum Kind {
        /** An expression that may call beans by name. */
        EXPRESSION,
        /** The member of another entity that owns a JPA relation. */
        MAPPED_BY,
        /** A JPQL query on one line, or folded from several literals. */
        QUERY,
        /** A JPQL query in a text block: its lines are those of the source. */
        QUERY_BLOCK
    }

    /** One kept string: where it is written, what it says and, when told, of which type. */
    record Written(Ctx ctx, int line, Kind kind, String text, @Nullable TExpr on) {}

    // regex: @bean.method( in an expression
    private static final Pattern BEAN_CALL =
            Pattern.compile("@([A-Za-z_$][\\w$]*)\\s*\\??\\.\\s*([A-Za-z_$][\\w$]*)\\s*\\(");

    /**
     * Keeps the strings of a declaration's annotations that may name something; {@code declared} is
     * the type a field or method is written with, null for other declarations.
     */
    static void keep(
            List<Written> out,
            Ctx ctx,
            Annotation[] anns,
            UnaryOperator<String> consts,
            IntUnaryOperator line,
            @Nullable TypeReference declared) {
        for (Annotation a : anns == null ? new Annotation[0] : anns) {
            AnnotationText.strings(
                    a,
                    consts,
                    (annotation, attribute, text, at) -> {
                        int here = line.applyAsInt(at.sourceStart);
                        if ("mappedBy".equals(attribute) && declared != null && !text.isBlank()) {
                            TExpr other = otherSide(a, declared);
                            out.add(new Written(ctx, here, Kind.MAPPED_BY, text, other));
                        } else if (query(a, annotation, attribute)) {
                            out.add(query(ctx, text, at, line));
                        } else if (BEAN_CALL.matcher(text).find()) {
                            out.add(new Written(ctx, here, Kind.EXPRESSION, text, null));
                        }
                    });
        }
    }

    /** Whether an attribute holds JPQL; {@code nativeQuery = true} says it is SQL. */
    private static boolean query(Annotation a, String annotation, String attribute) {
        if ("NamedQuery".equals(annotation)) {
            return "query".equals(attribute);
        }
        if (!"Query".equals(annotation)
                || !("value".equals(attribute) || "countQuery".equals(attribute))) {
            return false;
        }
        for (MemberValuePair p : a.memberValuePairs()) {
            if ("nativeQuery".equals(new String(p.name)) && p.value instanceof TrueLiteral) {
                return false;
            }
        }
        return true;
    }

    private static Written query(Ctx ctx, String text, Expression at, IntUnaryOperator line) {
        Kind kind = at instanceof TextBlock ? Kind.QUERY_BLOCK : Kind.QUERY;
        return new Written(ctx, line.applyAsInt(at.sourceStart), kind, text, null);
    }

    /** Keeps the query a {@code createQuery} call is given as text. */
    static void call(
            List<Written> out,
            Ctx ctx,
            MessageSend ms,
            UnaryOperator<String> consts,
            IntUnaryOperator line) {
        if (ms.arguments == null || !"createQuery".equals(new String(ms.selector))) {
            return;
        }
        String text = AnnotationText.text(ms.arguments[0], consts);
        if (text != null) {
            out.add(query(ctx, text, ms.arguments[0], line));
        }
    }

    /**
     * The entity a relation points at: {@code targetEntity}, else what a collection or map holds,
     * else the declared type.
     */
    private static TExpr otherSide(Annotation a, TypeReference declared) {
        for (MemberValuePair p : a.memberValuePairs()) {
            if ("targetEntity".equals(new String(p.name))
                    && p.value instanceof ClassLiteralAccess c) {
                return new TExpr.Named(Names.typePath(c.type));
            }
        }
        List<String> args = Names.typeArgs(declared);
        String name = args.isEmpty() ? Names.typePath(declared) : args.get(args.size() - 1);
        return new TExpr.Named(name);
    }

    private final SourceIndex index;
    private final Set<String> memberNames;
    private final TypeScope scope;
    private Map<String, Set<FType>> beans;
    private Map<String, Set<FType>> entities;

    WrittenUses(SourceIndex index, Set<String> memberNames) {
        this.index = Objects.requireNonNull(index);
        this.memberNames = Objects.requireNonNull(memberNames);
        this.scope = new TypeScope(index);
    }

    /** Adds the uses the files' strings hold to the index. */
    void add(List<SourceIndex.Parsed> parsed) {
        for (SourceIndex.Parsed p : parsed) {
            for (Written w : p.written()) {
                switch (w.kind()) {
                    case EXPRESSION -> beanCalls(w);
                    case MAPPED_BY -> path(w, w.on(), w.text().split("\\."));
                    case QUERY, QUERY_BLOCK -> jpql(w);
                }
            }
        }
    }

    /** Adds a use of each member on a dotted path that starts in a type. */
    private void path(Written w, TExpr on, String[] names) {
        TExpr owner = on;
        for (String name : names) {
            member(w, owner, name);
            owner = new TExpr.FieldOf(owner, name);
        }
    }

    private void member(Written w, TExpr on, String name) {
        if (memberNames.contains(name)) {
            (w.ctx().file.test ? index.testMemberUses : index.memberUsesByName)
                    .computeIfAbsent(name, k -> new ArrayList<>())
                    .add(new MemberUse(w.ctx(), w.line(), name, on));
        }
    }

    private void jpql(Written w) {
        for (Jpql.Use use : Jpql.uses(w.text(), this::entity, this::constructed, scope)) {
            Written here = w;
            if (w.kind() == Kind.QUERY_BLOCK) {
                long above = w.text().substring(0, use.at()).chars().filter(c -> c == '\n').count();
                int line = w.line() + 1 + Math.toIntExact(above);
                here = new Written(w.ctx(), line, w.kind(), w.text(), null);
            }
            if (use.member() != null) {
                member(here, new TExpr.Named(use.type().fqn), use.member());
                continue;
            }
            typeUse(here, use.type());
            if (use.arguments() >= 0) {
                call(here, new TExpr.Named(use.type().fqn), "<init>", use.arguments());
            }
        }
    }

    private void typeUse(Written w, FType type) {
        (w.ctx().file.test ? index.testTypeUses : index.typeUses)
                .computeIfAbsent(type.simple, k -> new ArrayList<>())
                .add(new TypeUse(w.ctx(), w.line(), type.simple, type.fqn, false));
    }

    /** The one entity of that name, or of that full name. */
    private @Nullable FType entity(String name) {
        if (entities == null) {
            entities = new HashMap<>();
            index.typesBySimple.values().forEach(ts -> ts.forEach(this::addEntity));
        }
        Set<FType> named = entities.getOrDefault(name, Set.of());
        if (named.size() == 1) {
            return named.iterator().next();
        }
        FType full = constructed(name);
        return full != null && full.annotations.contains("Entity") ? full : null;
    }

    private void addEntity(FType t) {
        if (!t.annotations.contains("Entity")) {
            return;
        }
        String name = t.simple;
        for (Marker m : t.markers) {
            for (String written : m.values().getOrDefault("name", List.of())) {
                if ("Entity".equals(m.simple()) && Marker.isString(written)) {
                    name = written.substring(1);
                }
            }
        }
        entities.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(t);
    }

    /** The one class a query names, by its full or else its simple name. */
    private @Nullable FType constructed(String name) {
        List<FType> full = index.typesByFqn.getOrDefault(name, List.of());
        List<FType> named = full.isEmpty() ? index.types(name) : full;
        return named.size() == 1 ? named.get(0) : null;
    }

    private void beanCalls(Written w) {
        Matcher m = BEAN_CALL.matcher(w.text());
        while (m.find()) {
            Set<FType> named = beans().getOrDefault(Marker.quoted(m.group(1)), Set.of());
            if (named.size() == 1) {
                FType bean = named.iterator().next();
                call(w, new TExpr.Named(bean.fqn), m.group(2), arguments(w.text(), m.end()));
            }
        }
    }

    /** The number of arguments after an open parenthesis; -1 when it does not close. */
    private static int arguments(String text, int from) {
        int depth = 0;
        int commas = 0;
        boolean any = false;
        char quote = 0;
        for (int i = from; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                quote = c == quote ? 0 : quote;
                continue;
            }
            if (c == '\'' || c == '"') {
                quote = c;
            } else if ("([{".indexOf(c) >= 0) {
                depth++;
            } else if (depth == 0 && c == ')') {
                return any ? commas + 1 : 0;
            } else if (")]}".indexOf(c) >= 0) {
                depth--;
            } else if (depth == 0 && c == ',') {
                commas++;
            }
            any |= !Character.isWhitespace(c);
        }
        return -1;
    }

    /** The bean classes of the main code by their quoted names. */
    private Map<String, Set<FType>> beans() {
        if (beans == null) {
            beans = new HashMap<>();
            index.typesBySimple.values().forEach(ts -> ts.forEach(this::addBeans));
        }
        return beans;
    }

    private void addBeans(FType t) {
        if (t.beanName != null) {
            Beans.names(t).known().forEach(name -> bean(name, t));
        }
        for (FMethod m : t.methods) {
            if (m.annotations.contains(SpringRules.BEAN) && m.ret != null) {
                List<FType> made = scope.named(m.ret, t.file, t);
                if (made.size() == 1) {
                    Beans.names(m).known().forEach(name -> bean(name, made.get(0)));
                }
            }
        }
    }

    private void bean(String name, FType type) {
        beans.computeIfAbsent(name, k -> new LinkedHashSet<>()).add(type);
    }

    private void call(Written w, TExpr on, String name, int argc) {
        if (argc < 0) {
            return;
        }
        Site site = new Site();
        site.ctx = w.ctx();
        site.line = w.line();
        site.name = name;
        site.recv = on;
        site.argc = argc;
        for (int i = 0; i < argc; i++) {
            site.args.add(new TExpr.Unknown());
        }
        (w.ctx().file.test ? index.testSitesByName : index.sitesByName)
                .computeIfAbsent(name, k -> new ArrayList<>())
                .add(site);
    }
}
