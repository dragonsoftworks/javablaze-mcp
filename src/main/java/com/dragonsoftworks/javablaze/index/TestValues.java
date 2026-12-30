package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Path and verb expressions of test request calls, with unknown parts and parameters. */
final class TestValues {

    private static final Set<String> VERBS =
            Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS", "TRACE");

    private static final int MAX_HELPER_DEPTH = 8;

    private record State(TestConsts consts, int depth, Set<FMethod> active) {
        State enter(FMethod method) {
            Set<FMethod> next = new HashSet<>(active);
            next.add(method);
            return new State(consts, depth + 1, next);
        }

        State arguments() {
            return new State(consts, depth + 1, active);
        }
    }

    sealed interface Piece permits Text, Any, Param {}

    record Text(String value) implements Piece {}

    record Any() implements Piece {}

    record Param(FMethod method, int index) implements Piece {}

    private TestValues() {}

    static List<Piece> value(ArgExpr e, FType type, @Nullable FMethod method, TestConsts consts) {
        return value(e, type, method, new State(consts, 0, Set.of()));
    }

    private static List<Piece> value(ArgExpr e, FType type, @Nullable FMethod method, State state) {
        if (e instanceof ArgExpr.Plus p) {
            return concat(
                    value(p.left(), type, method, state), value(p.right(), type, method, state));
        }
        if (e instanceof ArgExpr.Call call) {
            return expand(call, type, method, state, false);
        }
        return single(valuePiece(e, type, method, state.consts()));
    }

    private static Piece valuePiece(
            ArgExpr e, FType type, @Nullable FMethod method, TestConsts consts) {
        if (e instanceof ArgExpr.Lit l) {
            return new Text(l.text());
        }
        if (e instanceof ArgExpr.Ref r) {
            return refValue(r.id(), type, method, consts);
        }
        if (e instanceof ArgExpr.Qual q) {
            return text(consts.qualified(type, q.ids()));
        }
        return new Any();
    }

    private static Piece refValue(
            String id, FType type, @Nullable FMethod method, TestConsts consts) {
        int at = parameter(method, id);
        if (at >= 0) {
            return new Param(method, at);
        }
        TestConsts.Found local = consts.local(method, id);
        return local.there() ? text(local) : text(consts.simple(type, id));
    }

    private static Piece text(TestConsts.Found f) {
        return f.there() && f.value() != null ? new Text(f.value()) : new Any();
    }

    static List<Piece> verb(ArgExpr e, FType type, @Nullable FMethod method, TestConsts consts) {
        return verb(e, type, method, new State(consts, 0, Set.of()));
    }

    private static List<Piece> verb(ArgExpr e, FType type, @Nullable FMethod method, State state) {
        if (e instanceof ArgExpr.Plus p) {
            return concat(
                    verb(p.left(), type, method, state), verb(p.right(), type, method, state));
        }
        if (e instanceof ArgExpr.Call call) {
            return expand(call, type, method, state, true);
        }
        return single(verbPiece(e, type, method, state.consts()));
    }

    private static List<Piece> expand(
            ArgExpr.Call call, FType type, @Nullable FMethod method, State state, boolean forVerb) {
        TestConsts consts = state.consts();
        if (state.depth() >= MAX_HELPER_DEPTH) {
            return single(new Any());
        }
        FMethod callee = consts.target(call, type, method);
        if (callee == null || callee.owner == null || state.active().contains(callee)) {
            return single(new Any());
        }
        ArgExpr body = consts.returned(callee);
        if (body == null) {
            return single(new Any());
        }
        State inside = state.enter(callee);
        List<Piece> parts =
                forVerb
                        ? verb(body, callee.owner, callee, inside)
                        : value(body, callee.owner, callee, inside);
        return substitute(parts, callee, call.args(), method, type, state.arguments(), forVerb);
    }

    private static Piece verbPiece(
            ArgExpr e, FType type, @Nullable FMethod method, TestConsts consts) {
        if (e instanceof ArgExpr.Lit l) {
            return new Text(l.text());
        }
        if (e instanceof ArgExpr.Ref r) {
            return refVerb(r.id(), type, method, consts);
        }
        if (e instanceof ArgExpr.Qual q) {
            return qualVerb(q.ids(), type, consts);
        }
        return new Any();
    }

    private static Piece refVerb(
            String id, FType type, @Nullable FMethod method, TestConsts consts) {
        int at = parameter(method, id);
        if (at >= 0) {
            return new Param(method, at);
        }
        TestConsts.Found local = consts.local(method, id);
        if (local.there()) {
            return text(local);
        }
        TestConsts.Found f = consts.simple(type, id);
        if (f.there()) {
            return text(f);
        }
        return new Text(id.toUpperCase(Locale.ROOT));
    }

    private static Piece qualVerb(List<String> ids, FType type, TestConsts consts) {
        TestConsts.Found f = consts.qualified(type, ids);
        if (f.there()) {
            return f.value() != null ? new Text(f.value()) : new Any();
        }
        if (ids.isEmpty()) {
            return new Any();
        }
        return new Text(ids.get(ids.size() - 1).toUpperCase(Locale.ROOT));
    }

    private static int parameter(@Nullable FMethod method, String id) {
        return method == null ? -1 : method.paramNames.indexOf(id);
    }

    static boolean plausibleVerb(ArgExpr e, FMethod method, TestConsts consts) {
        if (e instanceof ArgExpr.Lit l) {
            return VERBS.contains(l.text().toUpperCase(Locale.ROOT));
        }
        if (e instanceof ArgExpr.Ref r) {
            return isVerb(r.id(), method, consts);
        }
        return e instanceof ArgExpr.Qual q && isQualVerb(q.ids(), method.owner, consts);
    }

    private static boolean isVerb(String id, FMethod method, TestConsts consts) {
        if (method.paramNames.contains(id) || VERBS.contains(id.toUpperCase(Locale.ROOT))) {
            return true;
        }
        TestConsts.Found f = consts.simple(method.owner, id);
        return f.there() && f.value() != null && VERBS.contains(f.value().toUpperCase(Locale.ROOT));
    }

    private static boolean isQualVerb(List<String> ids, FType type, TestConsts consts) {
        if (!ids.isEmpty() && VERBS.contains(ids.get(ids.size() - 1).toUpperCase(Locale.ROOT))) {
            return true;
        }
        TestConsts.Found f = consts.qualified(type, ids);
        return f.there() && f.value() != null && VERBS.contains(f.value().toUpperCase(Locale.ROOT));
    }

    static List<Piece> substitute(
            List<Piece> parts,
            FMethod callee,
            @Nullable List<ArgExpr> callArgs,
            FMethod caller,
            TestConsts consts,
            boolean forVerb) {
        return substitute(
                parts,
                callee,
                callArgs,
                caller,
                caller.owner,
                new State(consts, 0, Set.of()),
                forVerb);
    }

    private static List<Piece> substitute(
            List<Piece> parts,
            FMethod callee,
            @Nullable List<ArgExpr> callArgs,
            @Nullable FMethod caller,
            FType callerType,
            State state,
            boolean forVerb) {
        List<Piece> out = new ArrayList<>();
        for (Piece p : parts) {
            if (p instanceof Param param && param.method() == callee) {
                ArgExpr given =
                        callArgs != null && param.index() < callArgs.size()
                                ? callArgs.get(param.index())
                                : new ArgExpr.Unknown();
                List<Piece> replacement =
                        forVerb
                                ? verb(given, callerType, caller, state)
                                : value(given, callerType, caller, state);
                appendAll(out, replacement);
            } else if (p instanceof Param) {
                append(out, new Any());
            } else {
                append(out, p);
            }
        }
        return out;
    }

    static boolean hasParam(List<Piece> parts) {
        for (Piece p : parts) {
            if (p instanceof Param) {
                return true;
            }
        }
        return false;
    }

    static String render(List<Piece> parts) {
        StringBuilder out = new StringBuilder();
        for (Piece p : parts) {
            out.append(p instanceof Text t ? t.value() : "{}");
        }
        return out.toString();
    }

    static @Nullable String verbText(List<Piece> parts) {
        StringBuilder out = new StringBuilder();
        for (Piece p : parts) {
            if (!(p instanceof Text t)) {
                return null;
            }
            out.append(t.value());
        }
        String verb = out.toString().trim().toUpperCase(Locale.ROOT);
        return VERBS.contains(verb) ? verb : null;
    }

    static String pathOf(String raw) {
        String p = stripOrigin(raw);
        int query = p.indexOf('?');
        int fragment = p.indexOf('#');
        int cut = query < 0 ? fragment : fragment < 0 ? query : Math.min(query, fragment);
        if (cut >= 0) {
            p = p.substring(0, cut);
        }
        return p.isEmpty() || p.startsWith("/") ? p : "/" + p;
    }

    private static String stripOrigin(String raw) {
        int scheme = raw.indexOf("://");
        if (scheme > 0 && schemeName(raw.substring(0, scheme))) {
            int slash = raw.indexOf('/', scheme + 3);
            return slash < 0 ? "/" : raw.substring(slash);
        }
        if (!raw.startsWith("//")) {
            return raw;
        }
        int slash = raw.indexOf('/', 2);
        return slash < 0 ? "/" : raw.substring(slash);
    }

    private static boolean schemeName(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!Character.isLetterOrDigit(c) && c != '+' && c != '-' && c != '.') {
                return false;
            }
            if (i == 0 && !Character.isLetter(c)) {
                return false;
            }
        }
        return true;
    }

    private static List<Piece> single(Piece p) {
        List<Piece> out = new ArrayList<>();
        append(out, p);
        return out;
    }

    private static List<Piece> concat(List<Piece> left, List<Piece> right) {
        List<Piece> out = new ArrayList<>(left);
        appendAll(out, right);
        return out;
    }

    static void appendAll(List<Piece> out, List<Piece> more) {
        for (Piece p : more) {
            append(out, p);
        }
    }

    static void append(List<Piece> out, Piece p) {
        if (p instanceof Text t && t.value().isEmpty()) {
            return;
        }
        if (!out.isEmpty()) {
            Piece last = out.get(out.size() - 1);
            if (p instanceof Text t && last instanceof Text l) {
                out.set(out.size() - 1, new Text(l.value() + t.value()));
                return;
            }
            if (p instanceof Any && last instanceof Any) {
                return;
            }
        }
        out.add(p);
    }
}
