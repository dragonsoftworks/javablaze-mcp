package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.web.ts.Signatures;
import com.dragonsoftworks.javablaze.index.web.ts.Symbols;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.model.web.WebUse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The spec files that reach web declarations: themselves, through test helpers and main code. */
record WebTests(Lookup lookup) {

    private static final Pattern SPEC = Pattern.compile("\\.(spec|test)\\.[cm]?[jt]sx?$");
    // regex: a file in a test folder is a test or a helper; a call that opens a line tells
    private static final Pattern TEST_CALL =
            Pattern.compile("(?m)^\\s*(?:describe|it|test|suite|specify)(?:\\.\\w+)*\\s*\\(");

    /**
     * A declaration the walk goes up from.
     *
     * @param helper whether it stands in test code, so that only test code walks on
     * @param main whether the walk may go on through main code
     */
    private record Node(WebSymbol symbol, boolean helper, int depth, String via, boolean main) {}

    /** Whether a file is a test by its name, or stands in a test folder and calls a test. */
    boolean spec(String file) {
        return SPEC.matcher(file).find()
                || lookup.index.webTestFiles().contains(file)
                        && TEST_CALL
                                .matcher(String.join("\n", new Source(lookup).readLines(file)))
                                .find();
    }

    List<Tests.Found> of(List<WebSymbol> targets) {
        List<Tests.Found> found = new ArrayList<>();
        if (targets.isEmpty()) {
            return found;
        }
        Symbols symbols = lookup.index.symbols();
        Map<WebSymbol, Boolean> own = new HashMap<>();
        for (WebSymbol t : targets) {
            if (symbols.test(t)) {
                continue;
            }
            List<Tests.Found> of = walk(new Node(t, false, 0, null, true), 1, true, symbols, own);
            found.addAll(of.isEmpty() ? rendered(t, symbols, own) : of);
        }
        return found;
    }

    /** The specs of the nearest components that have some and whose templates use the symbol. */
    private List<Tests.Found> rendered(
            WebSymbol target, Symbols symbols, Map<WebSymbol, Boolean> own) {
        List<Tests.Found> found = new ArrayList<>();
        Set<WebSymbol> seen = new HashSet<>(Set.of(target));
        List<WebSymbol> level = List.of(target);
        for (int steps = 2; found.isEmpty() && !level.isEmpty(); steps++) {
            List<WebSymbol> next = new ArrayList<>();
            for (WebSymbol symbol : level) {
                for (WebUse u : symbols.uses(symbol)) {
                    WebSymbol by = u.template() ? symbols.around(u) : null;
                    if (by != null && seen.size() < UsedBy.ROW_BUDGET && seen.add(by)) {
                        Node from = new Node(by, false, 0, by.name(), false);
                        found.addAll(walk(from, steps, false, symbols, own));
                        next.add(by);
                    }
                }
            }
            level = next;
        }
        return found;
    }

    private List<Tests.Found> walk(
            Node from, int first, boolean expand, Symbols symbols, Map<WebSymbol, Boolean> own) {
        List<Tests.Found> found = new ArrayList<>();
        Map<WebSymbol, Boolean> seen = new HashMap<>();
        admit(from.symbol(), from.main(), seen);
        List<Node> level = List.of(from);
        for (int steps = first; !level.isEmpty() && seen.size() < UsedBy.ROW_BUDGET; steps++) {
            List<Node> next = new ArrayList<>();
            for (Node n : level) {
                uses(symbols, n, steps, found, seen, next);
                if (expand) {
                    expandComponent(symbols, n, seen, next, own);
                }
            }
            level = next;
        }
        return found;
    }

    /**
     * A member reached also walks its Angular component when that member brings none of its own.
     */
    private void expandComponent(
            Symbols symbols,
            Node n,
            Map<WebSymbol, Boolean> seen,
            List<Node> next,
            Map<WebSymbol, Boolean> own) {
        WebSymbol component = component(symbols, n.symbol());
        if (component == null) {
            return;
        }
        boolean alone = hidden(symbols, component, n.symbol()) || !hasOwn(symbols, n.symbol(), own);
        if (alone && admit(component, false, seen)) {
            next.add(new Node(component, false, 0, component.name(), false));
        }
    }

    /** Whether the walk from a member in main code reaches any spec. */
    private boolean hasOwn(Symbols symbols, WebSymbol member, Map<WebSymbol, Boolean> own) {
        Boolean known = own.get(member);
        if (known == null) {
            known = !walk(new Node(member, false, 0, null, true), 1, false, symbols, own).isEmpty();
            own.put(member, known);
        }
        return known;
    }

    /**
     * Lets a symbol into a walk; going on through main code subsumes a test-only visit.
     *
     * @return whether the walk has not reached it in this much yet
     */
    private static boolean admit(WebSymbol symbol, boolean main, Map<WebSymbol, Boolean> seen) {
        Boolean before = seen.get(symbol);
        if (before != null && (before || !main)) {
            return false;
        }
        seen.put(symbol, main);
        return true;
    }

    private void uses(
            Symbols symbols,
            Node n,
            int steps,
            List<Tests.Found> found,
            Map<WebSymbol, Boolean> seen,
            List<Node> next) {
        for (WebUse u : symbols.uses(n.symbol())) {
            if (u.test() && spec(u.file())) {
                found.add(new Tests.Found(u.file(), "", null, u.line(), steps, n.via()));
            } else if (u.test() || n.main() && !n.helper() && n.depth() < UsedBy.DEPTH) {
                walkOn(symbols, n, u, seen, next);
            }
        }
    }

    private static void walkOn(
            Symbols symbols, Node from, WebUse u, Map<WebSymbol, Boolean> seen, List<Node> next) {
        WebSymbol by = symbols.around(u);
        // a use by a class as a whole says nothing about who runs it
        if (by != null
                && (u.test() || !"class".equals(by.kind()))
                && admit(by, from.main(), seen)) {
            next.add(new Node(by, u.test(), from.depth() + 1, by.name(), from.main()));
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
    private static boolean hidden(Symbols symbols, WebSymbol component, WebSymbol member) {
        String name = member.name().substring(member.name().indexOf('.') + 1);
        Signatures.Signature written =
                symbols.signatures(component).get(member.line() + ":" + name);
        if (name.startsWith("#") || written != null && written.hidden()) {
            return true;
        }
        List<WebUse> uses = symbols.uses(member);
        return !uses.isEmpty() && uses.stream().allMatch(WebUse::template);
    }
}
