package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.model.web.WebUse;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** The spec files that reach web declarations: themselves, through test helpers and main code. */
record WebTests(Lookup lookup) {

    private static final Pattern SPEC = Pattern.compile("\\.(spec|test)\\.[cm]?[jt]sx?$");

    /** A member written private or protected, after its decorators. */
    private static final Pattern HIDDEN =
            Pattern.compile("(?s)^(@\\w+(\\([^)]*\\))?\\s+)*(private|protected)\\b.*");

    /**
     * A declaration the walk goes up from.
     *
     * @param helper whether it stands in test code, so that only test code walks on
     */
    private record Node(WebSymbol symbol, boolean helper, int depth, String via) {}

    static boolean spec(String file) {
        return SPEC.matcher(file).find();
    }

    List<Tests.Found> of(List<WebSymbol> targets) {
        List<Tests.Found> found = new ArrayList<>();
        if (targets.isEmpty()) {
            return found;
        }
        Symbols symbols = lookup.index.symbols();
        for (WebSymbol t : targets) {
            if (symbols.test(t)) {
                continue;
            }
            List<Tests.Found> own = walk(new Node(t, false, 0, null), true);
            WebSymbol component = component(symbols, t);
            if (component != null && (own.isEmpty() || hidden(symbols, t))) {
                own.addAll(walk(new Node(component, false, 0, component.name()), false));
            }
            found.addAll(own);
        }
        return found;
    }

    private List<Tests.Found> walk(Node from, boolean main) {
        Symbols symbols = lookup.index.symbols();
        List<Tests.Found> found = new ArrayList<>();
        Set<WebSymbol> seen = new HashSet<>(Set.of(from.symbol()));
        List<Node> level = List.of(from);
        for (int steps = 1; !level.isEmpty() && seen.size() < UsedBy.ROW_BUDGET; steps++) {
            List<Node> next = new ArrayList<>();
            for (Node n : level) {
                uses(symbols, n, main, steps, found, seen, next);
            }
            level = next;
        }
        return found;
    }

    private static void uses(
            Symbols symbols,
            Node n,
            boolean main,
            int steps,
            List<Tests.Found> found,
            Set<WebSymbol> seen,
            List<Node> next) {
        for (WebUse u : symbols.uses(n.symbol())) {
            if (u.test() && spec(u.file())) {
                found.add(new Tests.Found(u.file(), "", null, u.line(), steps, n.via()));
            } else if (u.test() || main && !n.helper() && n.depth() < UsedBy.DEPTH) {
                walkOn(symbols, n, u, seen, next);
            }
        }
    }

    private static void walkOn(
            Symbols symbols, Node from, WebUse u, Set<WebSymbol> seen, List<Node> next) {
        WebSymbol by = symbols.around(u);
        // a use by a class as a whole says nothing about who runs it
        if (by != null && (u.test() || !"class".equals(by.kind())) && seen.add(by)) {
            next.add(new Node(by, u.test(), from.depth() + 1, by.name()));
        }
    }

    /** The Angular component a member belongs to; null when it is no such member. */
    private static WebSymbol component(Symbols symbols, WebSymbol member) {
        int dot = member.name().indexOf('.');
        if (dot < 0) {
            return null;
        }
        String owner = member.name().substring(0, dot);
        return symbols.declared().stream()
                .filter(d -> d.file().equals(member.file()) && d.name().equals(owner))
                .filter(d -> symbols.angular(d).contains("template"))
                .findFirst()
                .orElse(null);
    }

    /** Whether no other code can name the member: private, protected or only in its template. */
    private boolean hidden(Symbols symbols, WebSymbol member) {
        String name = member.name().substring(member.name().indexOf('.') + 1);
        if (name.startsWith("#") || hiddenInSource(member)) {
            return true;
        }
        List<WebUse> uses = symbols.uses(member);
        return !uses.isEmpty() && uses.stream().allMatch(WebUse::template);
    }

    /** Whether the declaration is written private or protected, its decorators aside. */
    private boolean hiddenInSource(WebSymbol member) {
        List<String> lines = new Source(lookup).readLines(member.file());
        if (member.line() < 1 || member.line() > lines.size()) {
            return false;
        }
        int first = member.line() - 1;
        while (first > 0 && lines.get(first - 1).strip().startsWith("@")) {
            first--;
        }
        String text =
                String.join(
                        " ",
                        lines.subList(first, member.line()).stream().map(String::strip).toList());
        return HIDDEN.matcher(text).matches();
    }
}
