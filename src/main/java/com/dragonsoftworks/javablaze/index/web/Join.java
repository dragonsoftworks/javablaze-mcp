package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.Request;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;

/**
 * The join of web requests to Java routes: the one route a request reaches, when the match is
 * unambiguous. No match or a tie gives no edge.
 */
public final class Join {

    /** A route a request reaches. */
    public record Edge(Request request, Route route) {}

    private static final Comparator<Edge> ORDER =
            Comparator.comparing(Edge::request, Join::byRequest)
                    .thenComparing(Edge::route, Join::byRoute);

    private Join() {}

    /** The edges of {@code requests} to {@code routes}, with no context path. */
    public static List<Edge> join(List<Request> requests, List<Route> routes) {
        return join(requests, routes, route -> "", false);
    }

    /**
     * The edges of {@code requests} to {@code routes}, every route matching under {@code
     * contextPath} and with the bare path a dev proxy may forward.
     */
    public static List<Edge> join(
            List<Request> requests, List<Route> routes, @Nullable String contextPath) {
        String context = context(contextPath);
        return join(requests, routes, route -> context, false);
    }

    /** The edges of {@code requests} to {@code routes}, each route with its own context path. */
    public static List<Edge> join(
            List<Request> requests, List<Route> routes, Function<Route, String> contextPaths) {
        return join(requests, routes, contextPaths, false);
    }

    /**
     * As {@link #join(List, List, String)}, but an unknown part of a request never stands for a
     * literal route segment.
     */
    public static List<Edge> joinStrict(List<Request> requests, List<Route> routes) {
        return join(requests, routes, route -> "", true);
    }

    /** As {@link #join(List, List, Function)}, but strict about unknown parts. */
    public static List<Edge> joinStrict(
            List<Request> requests, List<Route> routes, Function<Route, String> contextPaths) {
        return join(requests, routes, contextPaths, true);
    }

    private static List<Edge> join(
            List<Request> requests,
            List<Route> routes,
            Function<Route, String> contextPaths,
            boolean strict) {
        List<Candidate> candidates = new ArrayList<>();
        for (Route route : routes) {
            if (route.path().isEmpty()) {
                continue;
            }
            String context = context(contextPaths.apply(route));
            candidates.add(candidate(route, route.path(), context));
            if (!context.isEmpty()) {
                candidates.add(candidate(route, context + route.path(), context));
            }
        }
        List<Edge> edges = new ArrayList<>();
        for (Request request : requests) {
            Route best = request.url().isEmpty() ? null : best(request, candidates, strict);
            if (best != null) {
                edges.add(new Edge(request, best));
            }
        }
        edges.sort(ORDER);
        return edges;
    }

    private static String context(@Nullable String contextPath) {
        if (contextPath == null || contextPath.isBlank() || "/".equals(contextPath)) {
            return "";
        }
        String path = contextPath.trim();
        return path.startsWith("/") ? path : "/" + path;
    }

    /** One route with its path split into segments, under its module's context path. */
    private record Candidate(Route route, List<String> segments, String context) {}

    private static Candidate candidate(Route route, String path, String context) {
        return new Candidate(route, segments(path), context);
    }

    /**
     * The route that agrees with the most request segments, unless there is a tie. A segment agrees
     * when both sides are the same literal or both are wildcards: a route literal that only an
     * unknown part of the request stands against is no evidence.
     */
    private static @Nullable Route best(
            Request request, List<Candidate> candidates, boolean strict) {
        Trimmed trimmed = withoutQueryTail(segments(request.url()));
        List<String> path = trimmed.segments();
        Route best = null;
        int score = -1;
        boolean tie = false;
        // a tie between routes of one verb and path (other handlers) still names one request row
        boolean sameRow = true;
        Candidate picked = null;
        for (Candidate candidate : candidates) {
            if (!matches(request.verb(), path, candidate, strict)) {
                continue;
            }
            if (trimmed.strict() && !agreeLast(path, candidate)) {
                continue;
            }
            int agreed = agreed(path, candidate);
            if (agreed > score) {
                best = candidate.route();
                picked = candidate;
                score = agreed;
                tie = false;
                sameRow = true;
            } else if (agreed == score) {
                tie = true;
                sameRow &= sameRow(candidate, picked);
                if (byRoute(candidate.route(), best) < 0) {
                    best = candidate.route();
                }
            }
        }
        return tie && !sameRow ? null : best;
    }

    private static boolean sameRow(Candidate one, Candidate other) {
        return one.context().equals(other.context())
                && one.route().verb().equals(other.route().verb())
                && one.route().path().equals(other.route().path());
    }

    /** The last segment of two paths: after a query tail only an identical last segment counts. */
    private static boolean agreeLast(List<String> path, Candidate candidate) {
        String a = path.get(path.size() - 1);
        String b = candidate.segments().get(candidate.segments().size() - 1);
        return !wildcard(a) && a.equals(b);
    }

    private record Trimmed(List<String> segments, boolean strict) {}

    /**
     * The path without an unknown part glued to the end of its last literal ({@code /alarms{}}, or
     * {@code /alarms{}&type=x}): it is the query a caller appends to the URL.
     */
    private static Trimmed withoutQueryTail(List<String> path) {
        if (path.isEmpty()) {
            return new Trimmed(path, false);
        }
        String last = path.get(path.size() - 1);
        int query = queryAt(last);
        // a parameter that follows an unknown part: the unknown part holds the question mark
        String kept = query > 0 ? last.substring(0, query) : last;
        while (kept.length() > 2 && kept.endsWith("{}")) {
            kept = kept.substring(0, kept.length() - 2);
        }
        if (kept.equals(last)) {
            return new Trimmed(path, false);
        }
        List<String> out = new ArrayList<>(path);
        out.set(out.size() - 1, kept);
        // one unknown before the query is the query itself: only an exact literal segment is sure
        return new Trimmed(out, query > 0 && unknowns(last, query) == 1);
    }

    /** The index of the {@code &} or {@code =} that follows an unknown part, or -1. */
    private static int queryAt(String segment) {
        int unknown = segment.indexOf("{}");
        if (unknown < 0) {
            return -1;
        }
        for (int i = unknown + 2; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '&' || c == '=') {
                return i;
            }
        }
        return -1;
    }

    /** How many unknown parts stand before {@code end} in a segment. */
    private static int unknowns(String segment, int end) {
        int count = 0;
        for (int at = segment.indexOf("{}");
                at >= 0 && at < end;
                at = segment.indexOf("{}", at + 2)) {
            count++;
        }
        return count;
    }

    private static int agreed(List<String> path, Candidate candidate) {
        int agreed = 0;
        int limit =
                catchAll(candidate) ? candidate.segments().size() - 1 : candidate.segments().size();
        for (int i = 0; i < path.size() && i < limit; i++) {
            String a = path.get(i);
            String b = candidate.segments().get(i);
            if (wildcard(a) ? wildcard(b) : a.equals(b)) {
                agreed++;
            }
        }
        return agreed;
    }

    private static boolean matches(
            String verb, List<String> path, Candidate candidate, boolean strict) {
        String routeVerb = candidate.route().verb();
        if (!"ANY".equals(routeVerb) && !verb.equals(routeVerb)) {
            return false;
        }
        List<String> route = candidate.segments();
        boolean catchAll = catchAll(candidate);
        int fixed = catchAll ? route.size() - 1 : route.size();
        if (path.size() < fixed || (!catchAll && path.size() != fixed)) {
            return false;
        }
        boolean unknownFacesLiteral = false;
        boolean literalFacesWildcard = false;
        for (int i = 0; i < fixed; i++) {
            String a = path.get(i);
            String b = route.get(i);
            if (!wildcard(a) && !wildcard(b) && !a.equals(b)) {
                return false;
            }
            unknownFacesLiteral |= wildcard(a) && !wildcard(b);
            literalFacesWildcard |= !wildcard(a) && wildcard(b);
        }
        if (catchAll) {
            for (int i = fixed; i < path.size(); i++) {
                literalFacesWildcard |= !wildcard(path.get(i));
            }
        }
        if (strict) {
            return !unknownFacesLiteral;
        }
        // each side hides what the other states: the route cannot be told from a coincidence
        return !(unknownFacesLiteral && literalFacesWildcard);
    }

    /** Whether the route's last segment matches any rest of the path. */
    private static boolean catchAll(Candidate candidate) {
        List<String> segments = candidate.segments();
        if (segments.isEmpty()) {
            return false;
        }
        String last = segments.get(segments.size() - 1);
        return "**".equals(last) || last.startsWith("{*") && last.endsWith("}");
    }

    /**
     * The path with every wildcard segment as {@code {}}, or null when it has no literal segment.
     */
    public static @Nullable String normal(String path) {
        if (!path.startsWith("/") || path.contains("?") || path.contains("#")) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        boolean literal = false;
        for (String s : segments(path)) {
            literal |= !wildcard(s);
            parts.add(wildcard(s) ? "{}" : s);
        }
        return literal ? "/" + String.join("/", parts) : null;
    }

    /** The segments of a path: no query or fragment, no empty segment, no trailing slash. */
    static List<String> segments(String path) {
        String clean = clean(path);
        if (clean.startsWith("/")) {
            clean = clean.substring(1);
        }
        return clean.isEmpty() ? List.of() : List.of(clean.split("/", -1));
    }

    private static String clean(String path) {
        String p = path;
        int query = p.indexOf('?');
        int fragment = p.indexOf('#');
        int cut = query < 0 ? fragment : fragment < 0 ? query : Math.min(query, fragment);
        if (cut >= 0) {
            p = p.substring(0, cut);
        }
        while (p.contains("//")) {
            p = p.replace("//", "/");
        }
        return p.endsWith("/") ? p.substring(0, p.length() - 1) : p;
    }

    /**
     * A segment that names no literal: {@code {x}}, {@code {*x}}, {@code {}}, {@code :x} or {@code
     * **}.
     */
    private static boolean wildcard(String segment) {
        return segment.startsWith(":")
                || "**".equals(segment)
                || (segment.startsWith("{") && segment.endsWith("}"));
    }

    private static int byRequest(Request a, Request b) {
        int c = a.file().compareTo(b.file());
        if (c == 0) {
            c = Integer.compare(a.line(), b.line());
        }
        if (c == 0) {
            c = a.verb().compareTo(b.verb());
        }
        if (c == 0) {
            c = a.url().compareTo(b.url());
        }
        if (c == 0) {
            c = a.function().compareTo(b.function());
        }
        return c;
    }

    private static int byRoute(Route a, Route b) {
        int c = a.verb().compareTo(b.verb());
        if (c == 0) {
            c = a.path().compareTo(b.path());
        }
        if (c == 0) {
            c = a.file().compareTo(b.file());
        }
        if (c == 0) {
            c = Integer.compare(a.line(), b.line());
        }
        if (c == 0) {
            c = text(a.handler(), b.handler());
        }
        if (c == 0) {
            c = text(a.owner(), b.owner());
        }
        if (c == 0) {
            c = text(a.recv(), b.recv());
        }
        if (c == 0) {
            c = Integer.compare(a.endLine(), b.endLine());
        }
        if (c == 0) {
            c = text(a.enclosing(), b.enclosing());
        }
        return c;
    }

    private static int text(@Nullable String a, @Nullable String b) {
        return Comparator.nullsFirst(Comparator.<String>naturalOrder()).compare(a, b);
    }
}
