package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.ReceiverTyping.T;
import com.dragonsoftworks.javablaze.model.Bean;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.FieldMapping;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** The helpers MapStruct calls: converters selected by qualifier or type, and lifecycle methods. */
public final class MapStructCalls {

    /** A method the mapper generates that calls a converter, callback or own helper method. */
    public record Call(FMethod caller, FMethod callee) {}

    private MapStructCalls() {}

    /**
     * The helpers MapStruct calls for a mapper's mapping methods: converters picked by qualifier or
     * unique source and target type, and lifecycle callbacks whose types fit.
     */
    public static List<Call> calls(Bean mapper, ReceiverTyping typing) {
        Mapper m = new Mapper(typing, helpers(mapper, typing), new LinkedHashSet<>());
        List<FMethod> methods = mapper.methods().stream().map(Bean.Declared::method).toList();
        for (Bean.Declared declared : mapper.methods()) {
            if (declared.method().isAbstract && !callback(declared.method())) {
                m.map(declared, methods);
            }
        }
        return List.copyOf(m.out());
    }

    /** One mapper: its typing, the methods it may call and the calls found so far. */
    private record Mapper(ReceiverTyping typing, List<Bean.Declared> helpers, Set<Call> out) {

        void map(Bean.Declared declared, List<FMethod> methods) {
            FMethod method = declared.method();
            List<MapStruct.Source> sources = MapStruct.sources(declared.holder(), method);
            if (mapsEntries(declared, sources) || mapsElements(declared, sources)) {
                return;
            }
            Optional<Bean> target = MapStruct.target(declared.holder(), method);
            if (target.isEmpty()) {
                return;
            }
            Set<String> written = new HashSet<>();
            List<FieldMapping> mappings = MapStruct.effectiveMappings(methods, method);
            List<Bean> spread = MapStruct.spread(sources, mappings);
            for (FieldMapping mapping : mappings) {
                if (mapping.target() != null && !mapping.target().isBlank() && !mapping.spreads()) {
                    written.add(first(mapping.target()));
                    explicit(declared, sources, target.get(), mapping);
                }
            }
            for (Bean.Property property : target.get().fields()) {
                String name = property.member().name();
                if (!written.contains(name)) {
                    convert(
                            declared,
                            null,
                            property(spread, name)
                                    .orElseGet(() -> sourceTypes(declared, sources, name)),
                            typing.propertyTypes(property));
                }
            }
            callbacks(declared, sources, target.get());
        }

        /** A method from a collection to a collection only calls the method for its elements. */
        private boolean mapsElements(Bean.Declared declared, List<MapStruct.Source> sources) {
            if (sources.size() != 1) {
                return false;
            }
            Optional<T> from =
                    only(typing.parameterTypes(declared, sources.get(0).at()))
                            .flatMap(typing::element);
            Optional<T> to = only(typing.returnTypes(declared)).flatMap(typing::element);
            String qualifier = declared.method().elementQualifier;
            if (qualifier != null) {
                convert(declared, qualifier, from.stream().toList(), to.stream().toList());
                return true;
            }
            return from.isPresent()
                    && to.isPresent()
                    && convert(declared, null, List.of(from.get()), List.of(to.get()));
        }

        /** A map method with a qualifier calls one method for the keys and one for the values. */
        private boolean mapsEntries(Bean.Declared declared, List<MapStruct.Source> sources) {
            FMethod method = declared.method();
            if (sources.size() != 1
                    || method.keyQualifier == null && method.valueQualifier == null) {
                return false;
            }
            Optional<T> from = only(typing.parameterTypes(declared, sources.get(0).at()));
            Optional<T> to = only(typing.returnTypes(declared));
            convert(
                    declared,
                    method.keyQualifier,
                    from.flatMap(MapStructCalls::key).stream().toList(),
                    to.flatMap(MapStructCalls::key).stream().toList());
            convert(
                    declared,
                    method.valueQualifier,
                    from.flatMap(typing::element).stream().toList(),
                    to.flatMap(typing::element).stream().toList());
            return true;
        }

        private void explicit(
                Bean.Declared caller,
                List<MapStruct.Source> sources,
                Bean target,
                FieldMapping mapping) {
            if (mapping.ignore() || mapping.expression() != null) {
                return;
            }
            boolean named = mapping.source() == null || mapping.source().isBlank();
            convert(
                    caller,
                    mapping.qualifiedByName(),
                    sourceTypes(caller, sources, named ? mapping.target() : mapping.source()),
                    leaf(target, mapping.target()).map(typing::propertyTypes).orElse(List.of()));
        }

        /** The types of a property of a source, or of a source parameter itself. */
        private List<T> sourceTypes(
                Bean.Declared caller, List<MapStruct.Source> sources, String path) {
            int dot = path.indexOf('.');
            String first = first(path);
            for (MapStruct.Source source : sources) {
                if (source.name().equals(first)) {
                    return dot < 0
                            ? typing.parameterTypes(caller, source.at())
                            : source.bean()
                                    .flatMap(b -> leaf(b, path.substring(dot + 1)))
                                    .map(typing::propertyTypes)
                                    .orElse(List.of());
                }
            }
            List<Bean> beans = sources.stream().flatMap(s -> s.bean().stream()).toList();
            return property(beans, path).orElse(List.of());
        }

        /** The types of a property of the first bean that has it. */
        private Optional<List<T>> property(List<Bean> beans, String path) {
            return beans.stream()
                    .flatMap(b -> leaf(b, path).stream())
                    .findFirst()
                    .map(typing::propertyTypes);
        }

        /** Adds the one helper that turns the source into the target, when there is one. */
        private boolean convert(
                Bean.Declared caller, String qualifier, List<T> source, List<T> target) {
            List<Bean.Declared> fits = converters(qualifier);
            if (qualifier == null || fits.size() > 1) {
                Optional<T> from = only(source);
                Optional<T> to = only(target);
                if (from.isEmpty() || to.isEmpty()) {
                    return false;
                }
                if (qualifier == null && typing.assignable(from.get(), to.get())) {
                    return false;
                }
                fits = fitting(fits, from.get(), to.get());
            }
            if (fits.size() == 1 && fits.get(0).method() != caller.method()) {
                out.add(new Call(caller.method(), fits.get(0).method()));
                return true;
            }
            return false;
        }

        /** The helpers for these types, else for what both hold. */
        private List<Bean.Declared> fitting(List<Bean.Declared> among, T from, T to) {
            List<Bean.Declared> fits =
                    among.stream()
                            .filter(h ->
                                    only(typing.parameterTypes(h, converted(h.method())))
                                                    .filter(p -> typing.assignable(from, p))
                                                    .isPresent()
                                            && only(typing.returnTypes(h))
                                                    .filter(r -> typing.assignable(r, to))
                                                    .isPresent())
                            .toList();
            Optional<T> held = typing.element(from);
            Optional<T> wanted = typing.element(to);
            return fits.isEmpty() && held.isPresent() && wanted.isPresent()
                    ? fitting(among, held.get(), wanted.get())
                    : fits;
        }

        private List<Bean.Declared> converters(String qualifier) {
            return helpers.stream()
                    .filter(h -> converted(h.method()) >= 0)
                    .filter(h -> h.method().ret != null && !callback(h.method()))
                    .filter(h ->
                            qualifier == null
                                    ? names(h.method()).isEmpty()
                                    : names(h.method()).contains(qualifier))
                    .toList();
        }

        private void callbacks(Bean.Declared caller, List<MapStruct.Source> sources, Bean target) {
            List<T> given =
                    sources.stream()
                            .flatMap(s -> typing.parameterTypes(caller, s.at()).stream())
                            .toList();
            for (Bean.Declared helper : helpers) {
                if (callback(helper.method()) && fits(helper, given, typing.type(target.type()))) {
                    out.add(new Call(caller.method(), helper.method()));
                }
            }
        }

        private boolean fits(Bean.Declared callback, List<T> sources, T target) {
            FMethod method = callback.method();
            for (int i = 0; i < method.params.size(); i++) {
                Set<String> annotations = method.paramAnnotations.get(i).keySet();
                List<T> given = annotations.contains(MapStruct.TARGET) ? List.of(target) : sources;
                boolean other = given == sources && !MapStruct.source(method, i);
                Optional<T> param = only(typing.parameterTypes(callback, i));
                if (!other
                        && (param.isEmpty()
                                || given.stream()
                                        .noneMatch(t -> typing.assignable(t, param.get())))) {
                    return false;
                }
            }
            return true;
        }
    }

    /** What a map is keyed by; empty for another type. */
    private static Optional<T> key(T map) {
        return map.decl() == null && map.args().size() == 2
                ? Optional.ofNullable(map.args().getFirst())
                : Optional.empty();
    }

    private static String first(String path) {
        int dot = path.indexOf('.');
        return (dot < 0 ? path : path.substring(0, dot)).trim();
    }

    private static Optional<T> only(List<T> types) {
        return types.size() == 1 ? Optional.ofNullable(types.get(0)) : Optional.empty();
    }

    /** The one parameter a converter converts; -1 when it has none, several or a target. */
    private static int converted(FMethod method) {
        int found = -1;
        for (int i = 0; i < method.params.size(); i++) {
            if (method.paramAnnotations.get(i).containsKey(MapStruct.TARGET)) {
                return -1;
            }
            if (MapStruct.source(method, i)) {
                if (found >= 0) {
                    return -1;
                }
                found = i;
            }
        }
        return found;
    }

    /** The mapper's own methods and those of the classes it uses. */
    private static List<Bean.Declared> helpers(Bean mapper, ReceiverTyping typing) {
        List<Bean.Declared> out = new ArrayList<>(mapper.methods());
        for (String name : mapperUses(mapper)) {
            List<FType> used = typing.namedTypes(name, mapper.type());
            if (used.size() == 1) {
                out.addAll(typing.bean(used.get(0)).methods());
            }
        }
        return out;
    }

    private static List<String> mapperUses(Bean mapper) {
        List<String> out = new ArrayList<>();
        for (Marker marker : mapper.type().markers) {
            if (!"Mapper".equals(marker.simple())) {
                continue;
            }
            for (String value : marker.values().getOrDefault("uses", List.of())) {
                String name = value.trim();
                if (name.endsWith(".class")) {
                    name = name.substring(0, name.length() - 6).trim();
                }
                if (!name.isEmpty()) {
                    out.add(name);
                }
            }
        }
        return out;
    }

    /** The names {@code @Named} gives a method: it is then called only by a qualifier. */
    private static List<String> names(FMethod method) {
        return method.markers.stream()
                .filter(m -> "Named".equals(m.simple()))
                .flatMap(m -> m.values().getOrDefault("value", List.of()).stream())
                .map(v -> Marker.isString(v) ? v.substring(1) : v)
                .toList();
    }

    private static boolean callback(FMethod method) {
        return method.annotationLines.keySet().stream()
                .map(Names::simple)
                .anyMatch(Set.of("BeforeMapping", "AfterMapping")::contains);
    }

    private static Optional<Bean.Property> leaf(Bean root, String dotted) {
        Optional<Bean> current = Optional.of(root);
        Optional<Bean.Property> last = Optional.empty();
        for (String part : dotted.split("\\.")) {
            last = current.flatMap(b -> b.property(part.trim()));
            current = last.flatMap(Bean.Property::type);
        }
        return last;
    }
}
