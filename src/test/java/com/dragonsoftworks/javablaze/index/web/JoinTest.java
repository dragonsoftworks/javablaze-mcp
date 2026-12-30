package com.dragonsoftworks.javablaze.index.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.web.Join.Edge;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.Request;

import org.junit.jupiter.api.Test;

import java.util.List;

/** Joining web requests to Java routes: literal, wildcard, most literal, tie, context path. */
class JoinTest {

    private static Request req(String verb, String url) {
        return new Request(verb, url, "src/api.ts", 10, "load");
    }

    private static Route route(String verb, String path) {
        return new Route(verb, path, "Orders.java", 20, "orders", "Odd");
    }

    private static List<Edge> join(Request request, Route... routes) {
        return Join.join(List.of(request), List.of(routes));
    }

    @Test
    void literal() {
        Route r = route("GET", "/orders/7");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7"), r)), join(req("GET", "/orders/7"), r));
    }

    @Test
    void wildcard() {
        Route r = route("GET", "/orders/{id}");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7"), r)), join(req("GET", "/orders/7"), r));
        assertEquals(
                List.of(new Edge(req("GET", "/orders/:id"), r)),
                join(req("GET", "/orders/:id"), r));
    }

    @Test
    void unknownPartMatchesWildcardRoute() {
        Route r = route("GET", "/orders/{id}");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/{}"), r)), join(req("GET", "/orders/{}"), r));
    }

    @Test
    void unknownPartNeverStandsForALiteralRouteSegmentInAStrictJoin() {
        Route r = route("GET", "/orders/new");
        assertTrue(Join.joinStrict(List.of(req("GET", "/orders/{}")), List.of(r)).isEmpty());
        assertEquals(1, join(req("GET", "/orders/{}"), r).size());
    }

    @Test
    void mostLiteralRouteWins() {
        Route wildcard = route("GET", "/orders/{id}");
        Route literal = route("GET", "/orders/new");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/new"), literal)),
                join(req("GET", "/orders/new"), wildcard, literal));
    }

    @Test
    void unknownPartPrefersTheWildcardRouteToTheLiteralOne() {
        Route wildcard = route("GET", "/orders/{id}");
        Route literal = route("GET", "/orders/new");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/{}"), wildcard)),
                join(req("GET", "/orders/{}"), wildcard, literal));
    }

    @Test
    void literalSegmentsOutweighAnUnknownPartThatHitsARouteLiteral() {
        Route info = route("GET", "/agent/info/{id}");
        Route events = route("GET", "/agent/{id}/events");
        assertEquals(
                List.of(new Edge(req("GET", "/agent/info/{}"), info)),
                join(req("GET", "/agent/info/{}"), info, events));
    }

    @Test
    void unknownPartGluedToTheEndIsAQuery() {
        Route plain = route("GET", "/alarms");
        Route alarmOf = route("GET", "/alarm/{id}/comment");
        Route pair = route("GET", "/alarm/{type}/{id}");
        assertEquals(
                List.of(new Edge(req("GET", "/alarms{}"), plain)),
                join(req("GET", "/alarms{}"), plain, route("GET", "/alarmsQuery")));
        assertEquals(
                List.of(new Edge(req("GET", "/alarm/{}/comment{}"), alarmOf)),
                join(req("GET", "/alarm/{}/comment{}"), alarmOf, pair));
        assertEquals(
                List.of(new Edge(req("GET", "/alarms{}&type={}"), plain)),
                join(req("GET", "/alarms{}&type={}"), plain));
        assertTrue(join(req("GET", "/alarms{}/x"), plain).isEmpty());
    }

    @Test
    void aQueryTailAfterAnUnknownOnlyMatchesALiteralRouteSegment() {
        Route tenant = route("GET", "/api/tenant/{tenantId}");
        Route edgeInfos = route("GET", "/api/tenant/edgeInfos");
        Route components = route("GET", "/api/components/{componentType}");
        Route groups = route("GET", "/api/entityGroupInfos/{groupType}");
        Route alarms = route("GET", "/api/alarms");
        assertTrue(join(req("GET", "/api/tenant/edgeInfos{}&type={}"), tenant).isEmpty());
        assertEquals(
                List.of(new Edge(req("GET", "/api/tenant/edgeInfos{}&type={}"), edgeInfos)),
                join(req("GET", "/api/tenant/edgeInfos{}&type={}"), tenant, edgeInfos));
        assertTrue(join(req("GET", "/api/components/{}&ruleChainType={}"), components).isEmpty());
        assertEquals(
                List.of(
                        new Edge(
                                req("GET", "/api/entityGroupInfos/{}{}&includeShared={}"), groups)),
                join(req("GET", "/api/entityGroupInfos/{}{}&includeShared={}"), groups));
        assertEquals(
                List.of(new Edge(req("GET", "/api/alarms{}&type={}"), alarms)),
                join(req("GET", "/api/alarms{}&type={}"), alarms));
        assertEquals(
                List.of(new Edge(req("GET", "/api/alarms{}=x"), alarms)),
                join(req("GET", "/api/alarms{}=x"), alarms));
    }

    @Test
    void routeHiddenFromBothSidesIsNoEdge() {
        assertTrue(
                join(req("GET", "/api/rpc/persistent/{}"), route("GET", "/api/{type}/{id}/fields"))
                        .isEmpty());
        assertEquals(1, join(req("GET", "/api/rpc/{}/x"), route("GET", "/api/rpc/{id}/x")).size());
    }

    @Test
    void tieGivesNoEdge() {
        Route a = route("GET", "/orders/{id}");
        Route b = route("GET", "/orders/{orderId}");
        assertTrue(join(req("GET", "/orders/7"), a, b).isEmpty());
    }

    @Test
    void tieOfOneVerbAndPathJoins() {
        Route a = new Route("GET", "/orders/{id}", "A.java", 20, "orders", "Odd");
        Route b = new Route("GET", "/orders/{id}", "B.java", 20, "customers", "Odd");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7"), a)), join(req("GET", "/orders/7"), b, a));
    }

    @Test
    void trailingSlashAndRepeatedSlashDrop() {
        Route r = route("GET", "/orders/7");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7/"), r)), join(req("GET", "/orders/7/"), r));
        assertEquals(
                List.of(new Edge(req("GET", "/orders//7"), r)), join(req("GET", "/orders//7"), r));
        Route slash = route("GET", "/orders/7/");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7"), slash)),
                join(req("GET", "/orders/7"), slash));
    }

    @Test
    void queryAndFragmentStripped() {
        Route r = route("GET", "/orders/7");
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7?page=2"), r)),
                join(req("GET", "/orders/7?page=2"), r));
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7#top"), r)),
                join(req("GET", "/orders/7#top"), r));
    }

    @Test
    void anyVerbMatchesEveryVerb() {
        Route r = route("ANY", "/ping");
        assertEquals(List.of(new Edge(req("POST", "/ping"), r)), join(req("POST", "/ping"), r));
    }

    @Test
    void verbMismatchGivesNoEdge() {
        Route r = route("POST", "/orders/7");
        assertTrue(join(req("GET", "/orders/7"), r).isEmpty());
    }

    @Test
    void contextPathMatchesPrefixedAndBarePaths() {
        Route r = route("GET", "/orders/7");
        assertEquals(
                List.of(new Edge(req("GET", "/api/orders/7"), r)),
                Join.join(List.of(req("GET", "/api/orders/7")), List.of(r), "/api"));
        assertEquals(
                List.of(new Edge(req("GET", "/orders/7"), r)),
                Join.join(List.of(req("GET", "/orders/7")), List.of(r), "/api"));
    }

    @Test
    void routesOfModulesWithDifferentContextPathsDoNotMix() {
        Route a = new Route("GET", "/orders/7", "a/A.java", 20, "orders", "A");
        Route b = new Route("GET", "/orders/7", "b/B.java", 20, "orders", "B");
        assertEquals(
                List.of(new Edge(req("GET", "/a/orders/7"), a)),
                Join.join(
                        List.of(req("GET", "/a/orders/7")),
                        List.of(a, b),
                        r -> {
                            return r == a ? "/a" : "/b";
                        }));
        assertEquals(
                List.of(new Edge(req("GET", "/b/orders/7"), b)),
                Join.join(
                        List.of(req("GET", "/b/orders/7")),
                        List.of(a, b),
                        r -> {
                            return r == a ? "/a" : "/b";
                        }));
    }

    @Test
    void noMatchGivesNothing() {
        Route r = route("GET", "/orders/7");
        assertTrue(join(req("GET", "/users/7"), r).isEmpty());
        assertTrue(join(req("GET", "/orders/7/extra"), r).isEmpty());
    }

    @Test
    void edgesAreSortedDeterministically() {
        Route r = route("GET", "/orders");
        Request second = new Request("GET", "/orders", "src/z.ts", 1, "load");
        Request first = new Request("GET", "/orders", "src/a.ts", 9, "load");
        List<Edge> edges = Join.join(List.of(second, first), List.of(r));
        assertEquals(List.of(new Edge(first, r), new Edge(second, r)), edges);
    }

    @Test
    void catchAllRoutePatternsMatchDeeperPaths() {
        Route search = route("GET", "/search/**");
        Route files = route("GET", "/files/{*path}");
        assertEquals(
                List.of(new Edge(req("GET", "/search/a/b"), search)),
                join(req("GET", "/search/a/b"), search));
        assertEquals(
                List.of(new Edge(req("GET", "/files/a/b/c"), files)),
                join(req("GET", "/files/a/b/c"), files));
        assertEquals(
                List.of(new Edge(req("GET", "/search"), search)),
                join(req("GET", "/search"), search));
    }
}
