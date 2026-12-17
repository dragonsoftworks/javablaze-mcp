package com.dragonsoftworks.javablaze.index.web;

import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.Request;

import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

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
        return join(requests, routes, "");
    }

    /** The edges of {@code requests} to {@code routes}, every route under {@code contextPath}. */
    public static List<Edge> join(
            List<Request> requests, List<Route> routes, @Nullable String contextPath) {
        String context = contextPath == null ? "" : contextPath;
        List<Candidate> candidates = new ArrayList<>();
        for (Route route : routes) {
            if (!route.path().isEmpty()) {
                candidates.add(candidate(route, context + route.path()));
            }
        }
        List<Edge> edges = new ArrayList<>();
        for (Request request : requests) {
            Route best = request.url().isEmpty() ? null : best(request, candidates);
            if (best != null) {
                edges.add(new Edge(request, best));
            }
        }
        edges.sort(ORDER);
        return edges;
    }

    /** One route with its path split into segments. */
    private record Candidate(Route route, List<String> segments) {}

    private static Candidate candidate(Route route, String path) {
        return new Candidate(route, segments(path));
    }

    /**
     * The route that agrees with the most request segments, unless there is a tie. A segment agrees
     * when both sides are the same literal or both are wildcards: a route literal that only an
     * unknown part of the request stands against is no evidence.
     */
    private static @Nullable Route best(Request request, List<Candidate> candidates) {
        List<String> path = withoutQueryTail(segments(request.url()));
        Route best = null;
        int score = -1;
        boolean tie = false;
        for (Candidate candidate : candidates) {
            if (!matches(request.verb(), path, candidate)) {
                continue;
            }
            int agreed = agreed(path, candidate);
            if (agreed > score) {
                best = candidate.route();
                score = agreed;
                tie = false;
            } else if (agreed == score) {
                tie = true;
            }
        }
        return tie ? null : best;
    }

    /**
     * The path without an unknown part glued to the end of its last literal ({@code /alarms{}}, or
     * {@code /alarms{}&type=x}): it is the query a caller appends to the URL.
     */
    private static List<String> withoutQueryTail(List<String> path) {
        if (path.isEmpty()) {
            return path;
        }
        String last = path.get(path.size() - 1);
        int amp = last.indexOf('&');
        // a parameter that follows an unknown part: the unknown part holds the question mark
        String kept = amp > 0 ? last.substring(0, amp) : last;
        while (kept.length() > 2 && kept.endsWith("{}")) {
            kept = kept.substring(0, kept.length() - 2);
        }
        if (kept.equals(last) || kept.endsWith("}") && kept.startsWith("{")) {
            return path;
        }
        List<String> out = new ArrayList<>(path);
        out.set(out.size() - 1, kept);
        return out;
    }

    private static int agreed(List<String> path, Candidate candidate) {
        int agreed = 0;
        for (int i = 0; i < path.size(); i++) {
            String a = path.get(i);
            String b = candidate.segments().get(i);
            if (wildcard(a) ? wildcard(b) : a.equals(b)) {
                agreed++;
            }
        }
        return agreed;
    }

    private static boolean matches(String verb, List<String> path, Candidate candidate) {
        String routeVerb = candidate.route().verb();
        if (!"ANY".equals(routeVerb) && !verb.equals(routeVerb)) {
            return false;
        }
        if (path.size() != candidate.segments().size()) {
            return false;
        }
        boolean unknownFacesLiteral = false;
        boolean literalFacesWildcard = false;
        for (int i = 0; i < path.size(); i++) {
            String a = path.get(i);
            String b = candidate.segments().get(i);
            if (!wildcard(a) && !wildcard(b) && !a.equals(b)) {
                return false;
            }
            unknownFacesLiteral |= wildcard(a) && !wildcard(b);
            literalFacesWildcard |= !wildcard(a) && wildcard(b);
        }
        // each side hides what the other states: the route cannot be told from a coincidence
        return !(unknownFacesLiteral && literalFacesWildcard);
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

    /** A segment that names no literal: {@code {x}}, {@code {}} or {@code :x}. */
    private static boolean wildcard(String segment) {
        return segment.startsWith(":") || (segment.startsWith("{") && segment.endsWith("}"));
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
