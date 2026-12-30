package com.dragonsoftworks.javablaze.rules;

import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.model.Bean;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.FieldMapping;
import com.dragonsoftworks.javablaze.model.Marker;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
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
        List<Call> out = new ArrayList<>();
        List<FMethod> helpers = helpers(mapper, typing);
        List<FMethod> methods = mapper.methods().stream().map(Bean.Declared::method).toList();
        for (Bean.Declared declared : mapper.methods()) {
            FMethod method = declared.method();
            if (!method.isAbstract || callback(method)) {
                continue;
            }
            Optional<Bean> written = MapStruct.target(mapper, method);
            if (written.isEmpty()) {
                continue;
            }
            Bean target = written.orElseThrow();
            List<MapStruct.Source> sources = MapStruct.sources(mapper, method);
            Set<String> overridden = new HashSet<>();
            for (FieldMapping mapping : MapStruct.effectiveMappings(methods, method)) {
                conversion(method, sources, target, mapping, helpers, overridden, typing, out);
            }
            for (MapStruct.Source source : sources) {
                source.bean()
                        .ifPresent(b ->
                                equalNames(b, target, overridden, method, helpers, typing, out));
            }
            callbacks(method, sources, target, helpers, typing, out);
        }
        return List.copyOf(new LinkedHashSet<>(out));
    }

    private static void conversion(
            FMethod method,
            List<MapStruct.Source> sources,
            Bean target,
            FieldMapping mapping,
            List<FMethod> helpers,
            Set<String> overridden,
            ReceiverTyping typing,
            List<Call> out) {
        if (mapping.target() == null || mapping.target().isBlank()) {
            return;
        }
        overridden.add(root(mapping.target()));
        if (mapping.ignore() || mapping.expression() != null) {
            return;
        }
        String sourcePath =
                mapping.source() == null || mapping.source().isBlank()
                        ? last(mapping.target())
                        : mapping.source();
        Bean.Property source = sourceLeaf(sources, sourcePath);
        Bean.Property written = leaf(target, mapping.target());
        if (source == null || written == null) {
            return;
        }
        FMethod helper =
                pick(
                        helpers,
                        mapping.qualifiedByName(),
                        typing.propertyTypes(source),
                        typing.propertyTypes(written),
                        method,
                        typing);
        if (helper != null) {
            out.add(new Call(method, helper));
        }
    }

    private static void equalNames(
            Bean source,
            Bean target,
            Set<String> overridden,
            FMethod method,
            List<FMethod> helpers,
            ReceiverTyping typing,
            List<Call> out) {
        for (Bean.Property read : source.fields()) {
            String name = read.member().name();
            if (overridden.contains(name)) {
                continue;
            }
            for (Bean.Property written : target.fields()) {
                if (!written.member().name().equals(name)) {
                    continue;
                }
                FMethod helper =
                        pick(
                                helpers,
                                null,
                                typing.propertyTypes(read),
                                typing.propertyTypes(written),
                                method,
                                typing);
                if (helper != null) {
                    out.add(new Call(method, helper));
                }
            }
        }
    }

    private static void callbacks(
            FMethod method,
            List<MapStruct.Source> sources,
            Bean target,
            List<FMethod> helpers,
            ReceiverTyping typing,
            List<Call> out) {
        List<ReceiverTyping.T> sourceTypes = new ArrayList<>();
        for (MapStruct.Source source : sources) {
            sourceTypes.addAll(typing.parameterTypes(method, source.at()));
        }
        ReceiverTyping.T targetType = typing.type(target.type());
        for (FMethod helper : helpers) {
            if ((callback(helper) && fits(helper, sourceTypes, targetType, typing))
                    && !out.contains(new Call(method, helper))) {
                out.add(new Call(method, helper));
            }
        }
    }

    private static boolean fits(
            FMethod callback,
            List<ReceiverTyping.T> sources,
            ReceiverTyping.T target,
            ReceiverTyping typing) {
        for (int i = 0; i < callback.params.size(); i++) {
            List<ReceiverTyping.T> param = typing.parameterTypes(callback, i);
            if (param.size() != 1) {
                return false;
            }
            Map<String, Integer> annotations = callback.paramAnnotations.get(i);
            if (annotations.containsKey("MappingTarget")) {
                if (!typing.assignable(target, param.get(0))) {
                    return false;
                }
            } else if (nonSource(annotations)) {
                continue;
            } else if (sources.stream()
                    .noneMatch(source -> typing.assignable(source, param.get(0)))) {
                return false;
            }
        }
        return true;
    }

    private static boolean nonSource(Map<String, Integer> annotations) {
        for (String name : annotations.keySet()) {
            String simple = Names.simple(name);
            if (Set.of("Context", "TargetType", "TargetPropertyName", "SourcePropertyName")
                    .contains(simple)) {
                return true;
            }
        }
        return false;
    }

    private static FMethod pick(
            List<FMethod> helpers,
            String qualifier,
            List<ReceiverTyping.T> source,
            List<ReceiverTyping.T> target,
            FMethod caller,
            ReceiverTyping typing) {
        if (source.size() != 1 || target.size() != 1) {
            return null;
        }
        ReceiverTyping.T from = source.get(0);
        ReceiverTyping.T to = target.get(0);
        boolean qualified = qualifier != null && !qualifier.isBlank();
        if (!qualified && typing.assignable(from, to)) {
            return null;
        }
        List<FMethod> fits = new ArrayList<>();
        for (FMethod helper : helpers) {
            if (helper == caller
                    || callback(helper)
                    || helper.ret == null
                    || helper.params.size() != 1
                    || (qualified && !named(helper, qualifier))) {
                continue;
            }
            List<ReceiverTyping.T> param = typing.parameterTypes(helper, 0);
            List<ReceiverTyping.T> result = typing.returnTypes(helper);
            if (param.size() != 1
                    || result.size() != 1
                    || !typing.assignable(from, param.get(0))
                    || !typing.assignable(result.get(0), to)) {
                continue;
            }
            fits.add(helper);
        }
        return fits.size() == 1 ? fits.get(0) : null;
    }

    private static List<FMethod> helpers(Bean mapper, ReceiverTyping typing) {
        List<FMethod> out = new ArrayList<>();
        Set<FMethod> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        mapper.methods()
                .forEach(d -> {
                    if (seen.add(d.method())) {
                        out.add(d.method());
                    }
                });
        for (String name : mapperUses(mapper)) {
            List<FType> used = typing.namedTypes(name, mapper.type());
            if (used.size() != 1) {
                continue;
            }
            for (Bean.Declared declared : typing.bean(used.get(0)).methods()) {
                if (seen.add(declared.method())) {
                    out.add(declared.method());
                }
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

    private static boolean named(FMethod method, String qualifier) {
        for (Marker marker : method.markers) {
            if (!"Named".equals(marker.simple())) {
                continue;
            }
            for (String value : marker.values().getOrDefault("value", List.of())) {
                String name = Marker.isString(value) ? value.substring(1) : value;
                if (qualifier.equals(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean callback(FMethod method) {
        for (String name : method.annotationLines.keySet()) {
            String simple = Names.simple(name);
            if ("BeforeMapping".equals(simple) || "AfterMapping".equals(simple)) {
                return true;
            }
        }
        return false;
    }

    private static String root(String dotted) {
        int dot = dotted.indexOf('.');
        return dot < 0 ? dotted.trim() : dotted.substring(0, dot).trim();
    }

    private static String last(String dotted) {
        int dot = dotted.lastIndexOf('.');
        return dot < 0 ? dotted.trim() : dotted.substring(dot + 1).trim();
    }

    private static Bean.Property sourceLeaf(List<MapStruct.Source> sources, String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        if (sources.size() == 1) {
            Bean.Property direct = leaf(sources.get(0).bean().orElse(null), path);
            if (direct != null) {
                return direct;
            }
        }
        int dot = path.indexOf('.');
        if (dot < 0) {
            return null;
        }
        String name = path.substring(0, dot).trim();
        String rest = path.substring(dot + 1);
        for (MapStruct.Source source : sources) {
            if (source.name().equals(name) && source.bean().isPresent()) {
                return leaf(source.bean().orElseThrow(), rest);
            }
        }
        return null;
    }

    private static Bean.Property leaf(Bean root, String dotted) {
        if (root == null || dotted == null || dotted.isBlank()) {
            return null;
        }
        Bean current = root;
        Bean.Property last = null;
        for (String part : dotted.split("\\.")) {
            if (current == null) {
                return null;
            }
            Optional<Bean.Property> found = current.property(part.trim());
            if (found.isEmpty()) {
                return null;
            }
            last = found.orElseThrow();
            current = last.type().orElse(null);
        }
        return last;
    }
}
