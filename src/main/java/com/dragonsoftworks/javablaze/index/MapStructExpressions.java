package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.rules.Endpoint;
import com.dragonsoftworks.javablaze.rules.MapStruct;

import java.util.List;
import java.util.Map;

/** Reads MapStruct expression Java code as the calls and fields of its mapper method. */
final class MapStructExpressions {

    private MapStructExpressions() {}

    static void add(FFile file, FMethod m, List<Site> sites, List<MemberUse> members) {
        if (m == null) {
            return;
        }
        List<String> codes = MapStruct.javaExpressions(m.mappings);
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
        for (Map.Entry<String, String> e : f.staticMembers.entrySet()) {
            String owner = f.staticPaths.get(e.getValue());
            if (owner != null) {
                b.append("import static ")
                        .append(owner)
                        .append('.')
                        .append(e.getKey())
                        .append(";\n");
            }
        }
        for (String owner : f.staticOwners) {
            String path = f.staticPaths.get(owner);
            if (path != null) {
                b.append("import static ").append(path).append(".*;\n");
            }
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
