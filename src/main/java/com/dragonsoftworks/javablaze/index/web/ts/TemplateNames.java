package com.dragonsoftworks.javablaze.index.web.ts;

import com.dragonsoftworks.javablaze.index.web.ts.Types.Member;

import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** What the names in a template stand for that no reference or block declares. */
final class TemplateNames {

    private final Types types;
    private final Generics generics;
    private final Places places;

    TemplateNames(Types types, Generics generics, Places places) {
        this.types = Objects.requireNonNull(types);
        this.generics = Objects.requireNonNull(generics);
        this.places = Objects.requireNonNull(places);
    }

    /** A name in a template: a pipe, an event, else a member of the component. */
    @Nullable Ty name(Node at, String name) {
        Source s = at.source;
        if (name.startsWith(PipeCalls.PIPE)) {
            Node pipe = s.pipes.get(name);
            Ty made =
                    pipe == null
                            ? TyValues.instance(types.value(Declarations.pipe(name)))
                            : new Ty.Inst(pipe, List.of());
            return types.member(made, "transform");
        }
        if (s.contexts.containsKey(name)) {
            return context(at, s.contexts.get(name));
        }
        List<Source.Event> events = s.events.get(name);
        return events == null
                ? types.member(new Ty.Inst(s.component, List.of()), name)
                : event(at, events);
    }

    /**
     * What the first directive that has a context guard says its context is, else what the outlets
     * of the template give it, else the source of the table it is a row of. An outlet inside the
     * template itself passes on what it was given.
     */
    private @Nullable Ty context(Node at, Source.Context context) {
        Map<String, Node> inputs = contextInputs(at, context);
        for (Node d : context.on()) {
            Ty.Inst directive = new Ty.Inst(d, generics.bound(d, inputs, 0));
            for (Member guard : types.members(directive, "ngTemplateContextGuard")) {
                Ty said = guarded(guard, directive);
                if (said != null) {
                    return said;
                }
            }
        }
        Node own = Scopes.around(at, "statement_block");
        Ty out = null;
        for (String name : context.given()) {
            Node given = at.source.given(name);
            if (given != null && (own == null || given.start < own.start || given.end > own.end)) {
                out = TyValues.union(out, types.of(given));
            }
        }
        return out == null && context.rows() != null
                ? row(types.of(at.source.given(context.rows())))
                : out;
    }

    /** What a table hands to the templates of its rows and cells. */
    private @Nullable Ty row(@Nullable Ty source) {
        return source != null && types.value(Declarations.ROW_CONTEXT) instanceof Ty.Fn f
                ? types.returned(generics.given(f, List.of(source)))
                : null;
    }

    private static Map<String, Node> contextInputs(Node at, Source.Context context) {
        Map<String, Node> inputs = new LinkedHashMap<>();
        context.inputs()
                .forEach((name, given) -> {
                    Node value = at.source.given(given);
                    if (value != null) {
                        inputs.put(name, value);
                    }
                });
        return inputs;
    }

    /** What a context guard says for a directive instance, or null when it says nothing. */
    private @Nullable Ty guarded(Member guard, Ty.Inst directive) {
        Node fn = guard.decls().get(0);
        Node says = fn.firstAt("return_type");
        if (says == null || !says.is("type_predicate")) {
            return null;
        }
        Ty.Fn called = generics.given(new Ty.Fn(fn, guard.env()), List.of(directive));
        return types.type(says.get("type"), called.env());
    }

    /** What an event hands over; the inputs beside it say what the class is generic in. */
    private @Nullable Ty event(Node at, List<Source.Event> events) {
        for (Source.Event e : events) {
            String output = Bindings.member(types, e.on(), e.name(), 0);
            if (output != null) {
                Map<String, Node> inputs = new LinkedHashMap<>();
                e.inputs().forEach((name, given) -> inputs.put(name, at.source.given(given)));
                List<Ty> args = generics.bound(e.on(), inputs, 0);
                return places.emitted(types.member(new Ty.Inst(e.on(), args), output));
            }
        }
        return null;
    }
}
