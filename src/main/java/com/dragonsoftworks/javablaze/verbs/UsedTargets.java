package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** What a used_by target names, and the targets one name stands for when it is several. */
final class UsedTargets {

    private final Lookup lookup;

    UsedTargets(Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup);
    }

    /** What a target names: a route, methods, types, inherited library calls or a config key. */
    record Resolved(
            List<Route> routes,
            List<FMethod> methods,
            List<FType> types,
            List<Lookup.Hit> inherited,
            List<Lookup.Member> members,
            boolean key) {

        boolean none() {
            return routes.isEmpty()
                    && methods.isEmpty()
                    && types.isEmpty()
                    && inherited.isEmpty()
                    && members.isEmpty()
                    && !key;
        }
    }

    /** One target a name stands for, with the label that names it when the name is several. */
    record Group(String label, Resolved resolved) {}

    Resolved resolve(String target) {
        List<Route> routes = Grammar.isRoute(target) ? lookup.routesAt(target) : List.of();
        List<FMethod> methods = methodsOf(target, routes);
        boolean plain = methods.isEmpty() && routes.isEmpty();
        List<FType> types = plain ? lookup.findTypes(target) : List.of();
        List<Lookup.Member> members = memberTargets(target, routes, types);
        boolean bare = plain && types.isEmpty() && members.isEmpty();
        List<Lookup.Hit> inherited = bare ? lookup.inheritedHits(target) : List.of();
        boolean key = bare && inherited.isEmpty() && lookup.config.known(target);
        return new Resolved(
                routes,
                key ? lookup.accessors(target) : methods,
                types,
                inherited,
                key ? lookup.boundMembers(target) : members,
                key);
    }

    /** As #resolve, among the test types; a route or a config key is never one. */
    Resolved resolveTest(String target) {
        List<FMethod> methods = lookup.findMethods(target, lookup::findTestTypes);
        List<FType> types = methods.isEmpty() ? lookup.findTestTypes(target) : List.of();
        List<Lookup.Member> members =
                methods.isEmpty() && types.isEmpty() && target.indexOf('(') < 0
                        ? lookup.findMembers(target, lookup::findTestTypes)
                        : List.of();
        return new Resolved(List.of(), methods, types, List.of(), members, false);
    }

    /** Members a target names. A name without parameters stands for a field and a method alike. */
    private List<Lookup.Member> memberTargets(
            String target, List<Route> routes, List<FType> types) {
        boolean free = routes.isEmpty() && types.isEmpty();
        return free && target.indexOf('(') < 0 ? lookup.findMembers(target) : List.of();
    }

    private List<FMethod> methodsOf(String target, List<Route> routes) {
        if (routes.isEmpty()) {
            return lookup.findMethods(target);
        }
        return routes.stream().flatMap(r -> lookup.handlerMethods(r).stream()).toList();
    }

    /**
     * The targets a resolved name stands for: a field and a method of one name are separate
     * targets, while the overloads of one method stay together.
     */
    List<Group> groups(Resolved r) {
        if (!r.routes().isEmpty()
                || !r.types().isEmpty()
                || !r.inherited().isEmpty()
                || r.key()
                || r.methods().isEmpty()
                || r.members().isEmpty()) {
            return List.of(new Group("", r));
        }
        if (r.methods().stream().allMatch(m -> m.recordAccessor)) {
            return List.of(new Group("", r));
        }
        List<Group> out = new ArrayList<>();
        out.add(new Group(methodLabel(r.methods()), only(r.methods(), List.of())));
        out.add(new Group(memberLabel(r.members()), only(List.of(), r.members())));
        return out;
    }

    private static Resolved only(List<FMethod> methods, List<Lookup.Member> members) {
        return new Resolved(List.of(), methods, List.of(), List.of(), members, false);
    }

    private static String methodLabel(List<FMethod> methods) {
        FMethod first = methods.get(0);
        String head = first.owner.display() + "." + first.name;
        if (methods.size() > 1) {
            return head + "(...)";
        }
        return head + "(" + String.join(",", first.params) + ")";
    }

    private static String memberLabel(List<Lookup.Member> members) {
        return members.get(0).display();
    }
}
