package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ConfigKeys;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * The reply for an unknown name: Not found, followed by up to five real names from the index: same
 * member name with other parameters or on another type, then the same type or member ignoring case,
 * then a small edit distance, then a type whose simple name contains the asked type name.
 */
final class NotFound {

    private final Lookup lookup;

    NotFound(Lookup lookup) {
        this.lookup = Objects.requireNonNull(lookup);
    }

    String reply(String target) {
        StringBuilder out = new StringBuilder("Not found: ").append(target);
        String asked = target.strip();
        if (lookup.index.onDisk(asked)) {
            return lookup.noOutline(asked);
        }
        AskedName name = AskedName.read(asked);
        List<Pick> picks = suggestions(asked, name);
        boolean own = picks.stream().anyMatch(p -> p.s().ownedBy(name.owner()));
        if (name.owner() != null && name.typeExists() && !own) {
            // the type is real and has nothing like it: what it does have beats strangers
            picks = picks.stream().filter(p -> p.tier() < Pick.FAR).toList();
            if (!"*".equals(name.member()) && !"<init>".equals(name.member())) {
                out.append("\nmembers: search ").append(name.owner()).append(".*");
            }
        }
        for (Pick p : picks) {
            Suggestion s = p.s();
            out.append('\n')
                    .append("did you mean  ")
                    .append(Lookup.rel(s.file()))
                    .append(':')
                    .append(s.line())
                    .append("  ")
                    .append(s.name());
        }
        return out.toString();
    }

    private List<Pick> suggestions(String asked, AskedName name) {
        List<Pick> keys = nearKeys(asked);
        if (!keys.isEmpty()) {
            return keys;
        }
        int space = asked.indexOf(' ');
        if (space > 0 && asked.startsWith("/", space + 1)) {
            return nearRoutes(asked.substring(0, space), asked.substring(space + 1));
        }
        List<FType> main = lookup.findTypes(name.typeQuery());
        List<FType> test = main.isEmpty() ? lookup.findTestTypes(name.typeQuery()) : List.of();
        Stream.concat(main.stream(), test.stream()).forEach(t -> name.typeNames().add(t.display()));
        NameRanking ranking = new NameRanking(name);
        if (!test.isEmpty()) {
            // a test type is asked: its own members, no strangers from main code
            return ranking.closest(javaNames(test));
        }
        List<Suggestion> all = javaNames(lookup.index.allTypes());
        addWebNames(all, name);
        List<Pick> picks = new ArrayList<>(ranking.closest(all));
        if (main.isEmpty()) {
            // a misspelt test type: test types fill what the main names leave
            ranking
                    .closest(
                            javaNames(lookup.index.testTypes().toList()).stream()
                                    .filter(Suggestion::type)
                                    .toList())
                    .stream()
                    .limit(Pick.SHOWN - picks.size())
                    .forEach(picks::add);
        }
        return picks;
    }

    private List<Suggestion> javaNames(List<FType> types) {
        List<Suggestion> all = new ArrayList<>();
        for (FType t : types) {
            if (t.simple.startsWith("<anon")) {
                continue;
            }
            all.add(
                    new Suggestion(
                            t.display(), t.file.path, t.line, true, t.simple, null, null, null));
            for (FMethod m : t.methods) {
                all.add(
                        new Suggestion(
                                m.display(),
                                m.owner.file.path,
                                m.line,
                                false,
                                m.owner.simple,
                                m.name,
                                m.owner.display(),
                                m.owner.fqn));
            }
            for (FMember m : t.members) {
                all.add(
                        new Suggestion(
                                t.display() + "." + m.name(),
                                t.file.path,
                                m.line(),
                                false,
                                t.simple,
                                m.name(),
                                t.display(),
                                t.fqn));
            }
        }
        return all;
    }

    /** Web declarations count too; a web type that is the asked owner is a real asked type. */
    private void addWebNames(List<Suggestion> all, AskedName asked) {
        for (WebSymbol d : lookup.index.symbols().declared()) {
            if (lookup.index.symbols().test(d) || lookup.index.symbols().generated(d)) {
                continue;
            }
            int at = d.name().lastIndexOf('.');
            boolean type = at < 0;
            if (type && d.name().equals(asked.owner())) {
                asked.typeNames().add(d.name());
            }
            String owner = type ? null : d.name().substring(0, at);
            all.add(
                    new Suggestion(
                            d.name(),
                            d.file(),
                            d.line(),
                            type,
                            type ? d.name() : owner,
                            type ? null : d.name().substring(at + 1),
                            owner,
                            owner));
        }
    }

    /**
     * The keys that share the most leading parts with a dotted lower-case name; none for other
     * names.
     */
    private List<Pick> nearKeys(String asked) {
        // regex: tells a config key from a Java name; a part starting with a capital is Java
        if (!asked.matches("[a-z][a-z0-9-]*(\\.[a-z0-9_\\[\\]-][A-Za-z0-9_\\[\\]-]*)+")) {
            return List.of();
        }
        String[] want = asked.split("\\.");
        List<Pick> picks = new ArrayList<>();
        for (String key : lookup.config.keys()) {
            String[] is = key.split("\\.");
            int shared = sharedParts(want, is);
            if (shared == 0 || (shared < 2 && want.length > 2)) {
                continue;
            }
            picks.add(
                    new Pick(
                            keySuggestion(key),
                            want.length + is.length - 2 * shared,
                            0,
                            NameDistance.distance(asked, key),
                            shared));
        }
        picks.sort(
                Comparator.comparingInt(Pick::tier)
                        .thenComparingInt(Pick::distance)
                        .thenComparing(p -> p.s().name()));
        return Pick.first(picks);
    }

    private static int sharedParts(String[] want, String[] is) {
        int shared = 0;
        while (shared < Math.min(want.length, is.length)
                && ConfigKeys.norm(want[shared]).equals(ConfigKeys.norm(is[shared]))) {
            shared++;
        }
        return shared;
    }

    /** A key is cited at its first line in a config file, else where it is bound. */
    private Suggestion keySuggestion(String key) {
        List<ConfigKeys.Line> lines = lookup.config.linesOf(key);
        if (lines.isEmpty()) {
            ConfigKeys.Bound b = lookup.config.boundTo(key).get(0);
            return Suggestion.plain(key, b.owner().file.path, b.bind().line());
        }
        return Suggestion.plain(key, lines.get(0).file(), lines.get(0).line());
    }

    /**
     * The routes closest to a path that is none: the same path first, then those that share its
     * first segments.
     */
    private List<Pick> nearRoutes(String verb, String path) {
        String[] asked = segments(path);
        List<Pick> picks = new ArrayList<>();
        for (Route r : lookup.index.routes()) {
            String[] is = segments(r.path());
            int shared = 0;
            while (shared < Math.min(asked.length, is.length)
                    && sameSegment(asked[shared], is[shared])) {
                shared++;
            }
            if (shared < Math.min(2, asked.length)) {
                continue;
            }
            picks.add(
                    new Pick(
                            Suggestion.plain(r.verb() + " " + r.path(), r.file(), r.line()),
                            asked.length + is.length - 2 * shared,
                            r.verb().equals(verb) ? 0 : 1,
                            NameDistance.distance(path, r.path()),
                            shared));
        }
        picks.sort(
                Comparator.comparingInt(Pick::tier)
                        .thenComparingInt(Pick::distance)
                        .thenComparingInt(Pick::rank)
                        .thenComparing(p -> p.s().name())
                        .thenComparing(p -> p.s().file()));
        return Pick.first(picks);
    }

    private static String[] segments(String path) {
        String bare = path.startsWith("/") ? path.substring(1) : path;
        // regex: splits a route path
        return bare.split("/");
    }

    private static boolean sameSegment(String asked, String is) {
        return is.startsWith("{")
                || asked.startsWith("{")
                || NameDistance.smallDistance(asked.toLowerCase(Locale.ROOT), is);
    }
}
