package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.FieldMapping;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.MapStruct;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/** Reads MapStruct expression Java code as the calls and fields of its mapper method. */
final class MapStructExpressions {

    private MapStructExpressions() {}

    static void add(FFile file, FMethod m, List<Site> sites, List<MemberUse> members) {
        if (m != null) {
            add(file, m, m.mappings, sites, members);
        }
    }

    /**
     * Adds to the index what the expressions a mapper method inherits use, read as written in that
     * method. To run once every type is known.
     */
    static void inherit(SourceIndex index, List<SourceIndex.Parsed> parsed, Set<String> names) {
        TypeScope scope = new TypeScope(index);
        Set<FMethod> done = Collections.newSetFromMap(new IdentityHashMap<>());
        for (SourceIndex.Parsed p : parsed) {
            for (FType type : p.file().types) {
                if (!MapStruct.mapper(type)) {
                    continue;
                }
                List<FMethod> methods =
                        scope.ancestry(type).stream().flatMap(t -> t.methods.stream()).toList();
                for (FMethod m : methods) {
                    if (m.isAbstract && m.inheritForward != null && done.add(m)) {
                        inherit(index, methods, m, names);
                    }
                }
            }
        }
    }

    private static void inherit(
            SourceIndex index, List<FMethod> methods, FMethod m, Set<String> names) {
        List<Site> sites = new ArrayList<>();
        List<MemberUse> members = new ArrayList<>();
        FFile file = m.owner.file;
        add(file, m, MapStruct.inheritedMappings(methods, m), sites, members);
        for (Site s : sites) {
            (file.test ? index.testSitesByName : index.sitesByName)
                    .computeIfAbsent(s.name, k -> new ArrayList<>())
                    .add(s);
        }
        for (MemberUse u : members) {
            if (names.contains(u.name())) {
                (file.test ? index.testMemberUses : index.memberUsesByName)
                        .computeIfAbsent(u.name(), k -> new ArrayList<>())
                        .add(u);
            }
        }
    }

    private static void add(
            FFile file,
            FMethod m,
            List<FieldMapping> mappings,
            List<Site> sites,
            List<MemberUse> members) {
        List<String> codes = MapStruct.javaExpressions(mappings);
        if (codes.isEmpty()) {
            return;
        }
        String path = file.path + "$expr.java";
        SourceIndex.Parsed parsed =
                Extractor.extract(SourceIndex.parser(), path, source(file, m, codes), Endpoint.ALL);
        for (Site s : parsed.sites()) {
            if (s.ctx == null || s.ctx.method == null || !s.ctx.method.name.startsWith("$e")) {
                continue;
            }
            s.ctx = m.ctx;
            s.line = m.line;
            sites.add(s);
        }
        for (MemberUse u : parsed.memberUses()) {
            if (u.ctx() == null
                    || u.ctx().method == null
                    || !u.ctx().method.name.startsWith("$e")) {
                continue;
            }
            members.add(new MemberUse(m.ctx, m.line, u.name(), u.owner()));
        }
    }

    private static String source(FFile f, FMethod m, List<String> codes) {
        StringBuilder b = new StringBuilder();
        if (!f.pkg.isEmpty()) {
            b.append("package ").append(f.pkg).append(";\n");
        }
        for (String full : f.single.values()) {
            b.append("import ").append(full).append(";\n");
        }
        for (String pkg : f.demand) {
            b.append("import ").append(pkg).append(".*;\n");
        }
        f.staticSingles.forEach((member, owners) ->
                owners.forEach(owner ->
                        b.append("import static ")
                                .append(owner)
                                .append('.')
                                .append(member)
                                .append(";\n")));
        for (String owner : f.staticDemand) {
            b.append("import static ").append(owner).append(".*;\n");
        }
        b.append("class $MapStructExpr {\n");
        for (int i = 0; i < codes.size(); i++) {
            b.append("  Object $e").append(i).append('(');
            appendParams(b, m);
            b.append(") { return (").append(codes.get(i)).append("); }\n");
        }
        b.append("}\n");
        return b.toString();
    }

    private static void appendParams(StringBuilder b, FMethod m) {
        for (int i = 0; i < m.params.size(); i++) {
            if (i > 0) {
                b.append(", ");
            }
            String type = i < m.writtenParams.size() ? m.writtenParams.get(i) : m.params.get(i);
            if (type == null || type.isBlank()) {
                type = "Object";
            }
            type = type.replace("...", "[]");
            String name = i < m.paramNames.size() ? m.paramNames.get(i) : "p" + i;
            b.append(type).append(' ').append(name);
        }
    }
}
