package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * The accessor calls of record patterns. A pattern says only the position of each component, so the
 * calls are named and listed once every type is known.
 */
final class RecordPatterns {

    private RecordPatterns() {}

    /** The sites whose name is written in the source. */
    static List<Site> written(List<Site> sites) {
        return sites.stream().filter(s -> s.component < 0).toList();
    }

    /** Lists each pattern's call under its component's name; none when the record is not known. */
    static void index(SourceIndex index, Collection<SourceIndex.Parsed> parsed) {
        TypeScope scope = new TypeScope(index);
        for (SourceIndex.Parsed p : parsed) {
            Map<String, List<Site>> byName =
                    p.file().test ? index.testSitesByName : index.sitesByName;
            for (Site s : p.sites()) {
                if (s.component < 0) {
                    continue;
                }
                List<String> names = components(scope, (TExpr.Named) s.recv, s.ctx);
                if (s.component < names.size()) {
                    s.name = names.get(s.component);
                    byName.computeIfAbsent(s.name, k -> new ArrayList<>()).add(s);
                }
            }
        }
    }

    private static List<String> components(TypeScope scope, TExpr.Named written, Ctx ctx) {
        String path = written.simple();
        List<FType> types =
                path.indexOf('.') < 0
                        ? scope.typeInScope(path, ctx.file, ctx.type)
                        // regex: splits a written dotted type name
                        : scope.qualified(path.split("\\."), ctx.file, ctx.type);
        return types.size() == 1 ? types.get(0).components() : List.of();
    }
}
