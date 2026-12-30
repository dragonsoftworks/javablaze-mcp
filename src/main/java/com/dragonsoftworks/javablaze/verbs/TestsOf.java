package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** {@code tests}: the test classes and spec files that reach any of some names or files. */
record TestsOf(Lookup lookup, UsedBy usedBy, SourceFiles files) {

    String of(List<String> names, int page) {
        StringBuilder out = new StringBuilder();
        List<Tests.Target> targets = new ArrayList<>();
        List<Tests.Found> own = new ArrayList<>();
        JavaTests java = new JavaTests(lookup);
        boolean any = false;
        for (String name : names) {
            String problem = add(name, targets, own, java);
            if (problem != null) {
                out.append(problem).append(problem.endsWith("\n") ? "" : "\n");
            } else {
                any = true;
            }
        }
        if (any) {
            Path root = Path.of(lookup.index.root);
            new Tests(lookup).list(out, targets, own, page, new TestRun(root));
        }
        return out.toString();
    }

    /** Adds what a name stands for; returns the reply that says why it stands for nothing. */
    private String add(
            String name, List<Tests.Target> targets, List<Tests.Found> own, JavaTests java) {
        SourceFiles.PathTarget path = SourceFiles.target(name);
        if (path != null) {
            List<String> found = files.filesNamed(path.path());
            if (found.size() > 1) {
                return SourceFiles.several(path.path(), found);
            }
            if (found.size() == 1) {
                addFile(found.get(0), targets, own, java);
                return null;
            }
            if (path.path().indexOf('/') >= 0) {
                return lookup.notFound(name);
            }
        }
        List<Tests.Target> named = usedBy.testTargets(name);
        targets.addAll(named);
        if (!named.isEmpty()) {
            return null;
        }
        List<FType> tests = lookup.findTestTypes(name);
        tests.forEach(t -> addOwn(java, t, own));
        return tests.isEmpty() ? lookup.notFound(name) : null;
    }

    private void addFile(
            String file, List<Tests.Target> targets, List<Tests.Found> own, JavaTests java) {
        if (new WebTests(lookup).spec(file)) {
            own.add(new Tests.Found(file, "", null, 1, 0, null));
            return;
        }
        List<FType> types =
                files.topTypes(file).stream()
                        .limit(1)
                        .flatMap(t -> t.file.types.stream())
                        .filter(t -> !t.local)
                        .toList();
        if (!types.isEmpty() && types.get(0).file.test) {
            types.stream().filter(t -> t.outer == null).forEach(t -> addOwn(java, t, own));
            return;
        }
        List<WebSymbol> web = files.topWeb(file);
        targets.add(
                new Tests.Target(
                        List.of(), List.of(), types, List.of(), List.of(), List.of(), false, web));
    }

    /** A test class that is asked for itself. */
    private static void addOwn(JavaTests java, FType t, List<Tests.Found> own) {
        for (FMethod m : java.runs(t)) {
            own.add(
                    new Tests.Found(
                            m.owner.file.path, t.display(), m.name, m.line, 0, null, t.file.path));
        }
    }
}
