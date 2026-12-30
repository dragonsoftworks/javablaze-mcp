package com.dragonsoftworks.javablaze.verbs;

import com.dragonsoftworks.javablaze.index.ConfigKeys;
import com.dragonsoftworks.javablaze.index.ReceiverTyping;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.index.web.Join;
import com.dragonsoftworks.javablaze.model.Ctx;
import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.MemberUse;
import com.dragonsoftworks.javablaze.model.Route;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TypeUse;
import com.dragonsoftworks.javablaze.model.web.WebSymbol;
import com.dragonsoftworks.javablaze.rules.spring.SpringListeners;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;

/** The by-name finders and row texts every verb shares; the one owner of how a hit reads. */
final class Lookup {

    /** The label every verb gives a library-inherited call site. */
    static final String LIBRARY_SUPERTYPE = "library supertype";

    final SourceIndex index;
    final ReceiverTyping typing;
    final ConfigKeys config;
    final SpringListeners listeners;

    Lookup(SourceIndex index) {
        this.index = index;
        this.typing = new ReceiverTyping(index);
        this.config = new ConfigKeys(index, typing);
        this.listeners = new SpringListeners(index);
    }

    private List<Join.Edge> edges;

    /** The web requests that reach a Java route, joined once on the first ask. */
    synchronized List<Join.Edge> webEdges() {
        if (edges == null) {
            edges = Join.join(index.web().requests(), index.routes());
        }
        return edges;
    }

    /** The routes the request named by {@code VERB url} or {@code file:line} reaches. */
    List<Route> requestRoutes(String target) {
        int colon = target.lastIndexOf(':');
        String file = colon > 0 ? target.substring(0, colon) : "";
        String digits = colon > 0 ? target.substring(colon + 1) : "";
        boolean cite = !digits.isEmpty() && digits.chars().allMatch(Character::isDigit);
        return webEdges().stream()
                .filter(e ->
                        cite
                                ? e.request().file().equals(file)
                                        && String.valueOf(e.request().line()).equals(digits)
                                : target.equals(e.request().verb() + " " + e.request().url()))
                .map(Join.Edge::route)
                .distinct()
                .toList();
    }

    /** The declarations of web code a name stands for. */
    List<WebSymbol> webSymbols(String name) {
        return index.webFiles().isEmpty() ? List.of() : index.symbols().find(name);
    }

    /** Whether a name stands for a method, a type or a member of the Java code. */
    boolean inJava(String name) {
        return !findMethods(name).isEmpty()
                || !findTypes(name).isEmpty()
                || !findMembers(name).isEmpty();
    }

    /** A call site that reaches a target; the tag says which overload it binds to. */
    record Hit(Site site, ReceiverTyping.Res res, String tag) {}

    /** A field, enum constant or record component and the type that declares it. */
    record Member(FType owner, FMember member) {

        String display() {
            return owner.display() + "." + member.name();
        }
    }

    /** A method inherited from a library supertype: no source declaration. */
    record LibraryCall(List<FType> owners, String member, Integer arity) {}

    /** A target text split into its owner part, member and optional parameter text. */
    private record Target(String owner, String member, String sig) {}

    // ---- targets

    List<FType> findTypes(String name) {
        String simple = Names.simple(name);
        return index.types(simple).stream()
                .filter(t ->
                        !name.contains(".")
                                || ("." + t.fqn).endsWith("." + name)
                                || ("." + t.display()).endsWith("." + name))
                .toList();
    }

    /** The target split at its last dot; null when it has no owner part or an open parenthesis. */
    private static Target split(String target) {
        if (target.endsWith("::new")) {
            String head = target.substring(0, target.length() - "::new".length()).strip();
            if (!head.isEmpty() && !head.contains("(")) {
                return new Target(head, "<init>", null);
            }
        }
        int paren = target.indexOf('(');
        if (paren >= 0 && !target.endsWith(")")) {
            return null;
        }
        String sig = paren < 0 ? null : target.substring(paren + 1, target.lastIndexOf(')'));
        String head = paren < 0 ? target : target.substring(0, paren);
        int dot = head.lastIndexOf('.');
        if (dot < 0) {
            return null;
        }
        String cleaned = Optional.ofNullable(sig).map(Lookup::normalizeSig).orElse(null);
        return new Target(head.substring(0, dot), head.substring(dot + 1), cleaned);
    }

    /**
     * A signature without spaces or type arguments; {@code Collection<String>} reads Collection.
     */
    private static String normalizeSig(String sig) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (int i = 0; i < sig.length(); i++) {
            char c = sig.charAt(i);
            if (Character.isWhitespace(c)) {
                continue;
            }
            if (c == '<') {
                depth++;
            } else if (c == '>' && depth > 0) {
                depth--;
            } else if (depth == 0) {
                out.append(c);
            }
        }
        return out.toString();
    }

    /** {@code Type(A)} and {@code Outer.Inner(A)} name the constructor as {@code <init>(A)}. */
    private static Target constructorTarget(String target) {
        int paren = target.indexOf('(');
        if (paren <= 0 || !target.endsWith(")")) {
            return null;
        }
        String head = target.substring(0, paren).strip();
        if (head.isEmpty() || head.contains(" ")) {
            return null;
        }
        String sig = normalizeSig(target.substring(paren + 1, target.length() - 1));
        return new Target(head, "<init>", sig);
    }

    List<FMethod> findMethods(String target) {
        Target t = split(target);
        List<FMethod> out = new ArrayList<>();
        if (t != null) {
            for (FType type : findTypes(t.owner())) {
                addNamed(out, type, t);
                // anonymous classes answer under the named type that encloses them
                for (FType anon : type.file.types) {
                    if (anon.simple.startsWith("<anon") && enclosingNamed(anon) == type) {
                        addNamed(out, anon, t);
                    }
                }
                addInherited(out, type, t);
            }
        }
        if (out.isEmpty()) {
            Target c = constructorTarget(target);
            if (c != null) {
                for (FType type : findTypes(c.owner())) {
                    addNamed(out, type, c);
                }
            }
        }
        return out;
    }

    /**
     * The types a target names that only inherit its method: calls on their siblings are not
     * theirs.
     */
    List<FType> inheritingOwners(String target) {
        Target t = split(target);
        if (t == null) {
            return List.of();
        }
        return findTypes(t.owner()).stream()
                .filter(ty -> !declares(ty, t) && ancestorDeclares(ty, t))
                .toList();
    }

    /**
     * Drops hits whose receiver is known and not the named type or one of its subtypes; unknown
     * receivers stay. A call on a supertype or sibling of the named type uses that type's own
     * declaration, not the named type's inherited one.
     */
    List<Hit> narrowed(List<Hit> hits, List<FType> named) {
        if (named.isEmpty()) {
            return hits;
        }
        return hits.stream()
                .filter(h -> {
                    List<FType> recv = typing.receiverTypes(h.site());
                    return recv.isEmpty()
                            || recv.stream()
                                    .anyMatch(r ->
                                            named.stream().anyMatch(n -> typing.isSubtype(r, n)));
                })
                .toList();
    }

    /** The type declares no such method: the nearest supertype that does answers. */
    private void addInherited(List<FMethod> out, FType type, Target t) {
        if (declares(type, t)) {
            return;
        }
        List<FType> up = typing.ancestry(type);
        for (FType a : up.subList(1, up.size())) {
            addNamed(out, a, t);
            if (declares(a, t)) {
                return;
            }
        }
    }

    private boolean ancestorDeclares(FType type, Target t) {
        List<FType> up = typing.ancestry(type);
        return up.subList(1, up.size()).stream().anyMatch(a -> declares(a, t));
    }

    private static FType enclosingNamed(FType type) {
        FType o = type.outer;
        while (o != null && o.simple.startsWith("<anon")) {
            o = o.outer;
        }
        return o;
    }

    private static boolean declares(FType type, Target t) {
        List<FMethod> own = new ArrayList<>();
        addNamed(own, type, t);
        return !own.isEmpty();
    }

    private static void addNamed(List<FMethod> out, FType type, Target t) {
        for (FMethod m : type.methods) {
            if (m.name.equals(t.member()) && (t.sig() == null || written(m, t.sig()))) {
                out.add(m);
            }
        }
    }

    /**
     * Whether the signature is the method's; its varargs type may be written {@code T[]} or {@code
     * T...}.
     */
    private static boolean written(FMethod m, String sig) {
        String params = String.join(",", m.params);
        return params.equals(sig)
                || (m.varargs && ((params + "[]").equals(sig) || (params + "...").equals(sig)));
    }

    /** The members a {@code Type.NAME} target names; none when it has parameters or no owner. */
    List<Member> findMembers(String target) {
        Target t = split(target);
        if (t == null || t.sig() != null) {
            return List.of();
        }
        List<Member> out = new ArrayList<>();
        for (FType type : findTypes(t.owner())) {
            FMember m = type.member(t.member());
            FType owner = type;
            if (m == null) {
                List<FType> up = typing.ancestry(type);
                for (FType a : up.subList(1, up.size())) {
                    m = a.member(t.member());
                    if (m != null) {
                        owner = a;
                        break;
                    }
                }
            }
            if (m != null) {
                out.add(new Member(owner, m));
            }
        }
        return out;
    }

    /** The written names that resolve to one of the members, in project or in test code. */
    List<MemberUse> memberUses(List<Member> members, boolean test) {
        List<MemberUse> out = new ArrayList<>();
        for (String name : members.stream().map(m -> m.member().name()).distinct().toList()) {
            for (MemberUse u : test ? index.testMemberUses(name) : index.memberUses(name)) {
                boolean hit =
                        typing.memberOwners(u).stream()
                                .anyMatch(o ->
                                        members.stream()
                                                .anyMatch(m ->
                                                        m.owner() == o
                                                                && m.member().name().equals(name)));
                if (hit) {
                    out.add(u);
                }
            }
        }
        return byPosition(out, u -> u.ctx().file.path, MemberUse::line);
    }

    /** The library call a target names, or null when it names a declared method or none. */
    LibraryCall libraryCall(String target) {
        Target t = split(target);
        if (t == null || !findMethods(target).isEmpty()) {
            return null;
        }
        List<FType> owners =
                findTypes(t.owner()).stream()
                        .filter(o -> typing.librarySupertypeCall(o, t.member()))
                        .toList();
        if (owners.isEmpty()) {
            return null;
        }
        return new LibraryCall(owners, t.member(), t.sig() == null ? null : paramCount(t.sig()));
    }

    private static int paramCount(String sig) {
        if (sig.isEmpty()) {
            return 0;
        }
        int n = 1;
        int depth = 0;
        for (char c : sig.toCharArray()) {
            depth += c == '<' ? 1 : c == '>' ? -1 : 0;
            n += c == ',' && depth == 0 ? 1 : 0;
        }
        return n;
    }

    /** Library-inherited call sites of a method target; empty when the target is not one. */
    List<Hit> inheritedHits(String target) {
        LibraryCall lc = libraryCall(target);
        return lc == null ? List.of() : libraryHits(lc);
    }

    private List<Hit> libraryHits(LibraryCall lc) {
        List<Hit> hits = new ArrayList<>();
        for (Site s : index.sites(lc.member())) {
            if (lc.arity() != null && s.argc != lc.arity()) {
                continue;
            }
            boolean exact =
                    typing.receiverTypes(s).stream()
                            .anyMatch(r -> lc.owners().stream().anyMatch(o -> o.fqn.equals(r.fqn)));
            ReceiverTyping.Res r = exact ? typing.resolve(s) : null;
            if (r != null && r.candidates().isEmpty() && "library".equals(r.how())) {
                hits.add(new Hit(s, new ReceiverTyping.Res(List.of(), LIBRARY_SUPERTYPE), null));
            }
        }
        return byPosition(hits, h -> h.site().ctx.file.path, h -> h.site().line);
    }

    // ---- not found

    /** One real name from the index that a misspelling could mean. */
    private record Suggestion(
            String name,
            String file,
            int line,
            boolean type,
            String simple,
            String member,
            String owner,
            String ownerFqn) {}

    private record Pick(Suggestion s, int tier, int rank, int distance, int shared) {}

    /**
     * Not found, followed by up to five real names from the index: same member name with other
     * parameters or on another type, then the same type or member ignoring case, then a small edit
     * distance, then a type whose simple name contains the asked type name.
     */
    String notFound(String target) {
        List<Pick> picks = suggestions(target);
        if (picks.isEmpty()) {
            return "Not found: " + target;
        }
        StringBuilder out = new StringBuilder("Not found: ").append(target);
        for (Pick p : picks) {
            Suggestion s = p.s();
            out.append('\n')
                    .append("did you mean  ")
                    .append(rel(s.file()))
                    .append(':')
                    .append(s.line())
                    .append("  ")
                    .append(s.name());
        }
        return out.toString();
    }

    /**
     * The keys that share the most leading parts with a dotted lower-case name; none for other
     * names.
     */
    private List<Pick> nearKeys(String asked) {
        // regex: tells a config key from a Java name
        if (!asked.matches("[a-z][a-z0-9-]*(\\.[A-Za-z0-9_\\[\\]-]+)+")) {
            return List.of();
        }
        String[] want = asked.split("\\.");
        List<Pick> picks = new ArrayList<>();
        for (String key : config.keys()) {
            String[] is = key.split("\\.");
            int shared = 0;
            while (shared < Math.min(want.length, is.length)
                    && ConfigKeys.norm(want[shared]).equals(ConfigKeys.norm(is[shared]))) {
                shared++;
            }
            if (shared == 0 || (shared < 2 && want.length > 2)) {
                continue;
            }
            String file;
            int line;
            List<ConfigKeys.Line> lines = config.linesOf(key);
            if (lines.isEmpty()) {
                ConfigKeys.Bound b = config.boundTo(key).get(0);
                file = b.owner().file.path;
                line = b.bind().line();
            } else {
                file = lines.get(0).file();
                line = lines.get(0).line();
            }
            Suggestion s = new Suggestion(key, file, line, false, "", null, null, null);
            picks.add(
                    new Pick(
                            s,
                            want.length + is.length - 2 * shared,
                            0,
                            distance(asked, key),
                            shared));
        }
        picks.sort(
                Comparator.comparingInt(Pick::tier)
                        .thenComparingInt(Pick::distance)
                        .thenComparing(p -> p.s().name()));
        return picks.size() > 5 ? List.copyOf(picks.subList(0, 5)) : picks;
    }

    private List<Pick> suggestions(String target) {
        String asked = target.strip();
        List<Pick> keys = nearKeys(asked);
        if (!keys.isEmpty()) {
            return keys;
        }
        int space = asked.indexOf(' ');
        if (space > 0 && asked.startsWith("/", space + 1)) {
            return nearRoutes(asked.substring(0, space), asked.substring(space + 1));
        }
        if (asked.endsWith("::new")) {
            asked = asked.substring(0, asked.length() - "::new".length()) + "()";
        }
        int paren = asked.indexOf('(');
        String head = paren >= 0 ? asked.substring(0, paren) : asked;
        int dot = head.lastIndexOf('.');
        // a method or field asked without its type
        String bare = dot < 0 && !head.isEmpty() && !asked.endsWith("::new") ? head : null;
        boolean constructor = paren > 0 && dot < 0 && Character.isUpperCase(head.charAt(0));
        String askedOwnerRaw = dot > 0 ? head.substring(0, dot) : (constructor ? head : null);
        String askedMember = constructor ? "<init>" : (dot > 0 ? head.substring(dot + 1) : null);
        String headSimple = Names.simple(head);
        String askedOwnerSimple = askedOwnerRaw == null ? null : Names.simple(askedOwnerRaw);
        String askedType = askedOwnerRaw != null ? askedOwnerSimple : headSimple;
        String typeQuery = (dot > 0 && !constructor) ? askedOwnerRaw : head;
        Set<String> askedTypeFqns = new HashSet<>();
        findTypes(typeQuery).forEach(t -> askedTypeFqns.add(t.fqn));
        boolean askedTypeExists = !askedTypeFqns.isEmpty();
        String askedTypeLow = askedType.toLowerCase(Locale.ROOT);
        String askedOwnerLow =
                askedOwnerSimple == null ? null : askedOwnerSimple.toLowerCase(Locale.ROOT);
        String askedMemberLow = askedMember == null ? null : askedMember.toLowerCase(Locale.ROOT);
        List<Suggestion> all = new ArrayList<>();
        for (FType t : index.allTypes()) {
            if (t.simple.startsWith("<anon")) {
                continue;
            }
            all.add(new Suggestion(t.fqn, t.file.path, t.line, true, t.simple, null, null, null));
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
        Set<String> webTypes = new HashSet<>();
        for (WebSymbol d : index.symbols().declared()) {
            if (index.symbols().test(d) || index.symbols().generated(d)) {
                continue;
            }
            int at = d.name().lastIndexOf('.');
            if (at < 0) {
                webTypes.add(d.name());
                all.add(
                        new Suggestion(
                                d.name(), d.file(), d.line(), true, d.name(), null, null, null));
            } else {
                String owner = d.name().substring(0, at);
                all.add(
                        new Suggestion(
                                d.name(),
                                d.file(),
                                d.line(),
                                false,
                                owner,
                                d.name().substring(at + 1),
                                owner,
                                owner));
            }
        }
        if (askedOwnerRaw != null && webTypes.contains(askedOwnerRaw)) {
            askedTypeExists = true;
            askedTypeFqns.add(askedOwnerRaw);
        }
        List<Pick> picks = new ArrayList<>();
        for (Suggestion s : all) {
            if (s.name().equals(asked)) {
                continue;
            }
            boolean ctor = !s.type() && s.member().equals("<init>");
            boolean ownerSame = ownerMatches(s, askedOwnerRaw);
            boolean related =
                    askedOwnerSimple == null || relatedOwner(askedOwnerSimple, s.simple());
            if (!s.type() && !ownerSame && !related) {
                continue;
            }
            boolean typeItself = s.type() && askedTypeExists && askedTypeFqns.contains(s.name());
            if (typeItself) {
                continue;
            }
            boolean ownMember =
                    !s.type()
                            && !ctor
                            && ownerSame
                            && askedTypeExists
                            && askedMemberLow != null
                            && (s.member().equalsIgnoreCase(askedMemberLow)
                                    || smallDistance(askedMemberLow, s.member()));
            int tier = 0;
            int rank = 0;
            int dist = 0;
            int shared = 0;
            if (!s.type() && askedMember != null && s.member().equals(askedMember)) {
                if (ctor && !ownerSame) {
                    continue;
                }
                tier = 1;
                rank = ownerSame ? 0 : 1;
                if (!s.type() && !ownerSame) {
                    shared = sharedWords(askedOwnerSimple, s.simple());
                    dist = distance(askedOwnerLow, s.simple().toLowerCase(Locale.ROOT));
                }
            } else if (!s.type() && bare != null && s.member().equalsIgnoreCase(bare)) {
                tier = s.member().equals(bare) ? 1 : 4;
            } else if (!s.type() && ctor && paren >= 0 && ownerMatches(s, head)) {
                tier = 1;
                rank = 0;
            } else if (ownMember) {
                tier = 2;
                rank = s.member().equalsIgnoreCase(askedMember) ? 0 : 1;
                dist = distance(askedMemberLow, s.member().toLowerCase(Locale.ROOT));
            } else if (s.type()
                    && (s.simple().equalsIgnoreCase(askedType)
                            || s.simple().equalsIgnoreCase(headSimple)
                            || s.name().equalsIgnoreCase(head))) {
                tier = 3;
            } else if (!s.type()
                    && !ctor
                    && askedMemberLow != null
                    && s.member().equalsIgnoreCase(askedMemberLow)) {
                tier = 3;
            } else if (s.type()
                    && (smallDistance(askedTypeLow, s.simple())
                            || smallDistance(askedOwnerLow, s.simple()))) {
                tier = 4;
                String simpleLow = s.simple().toLowerCase(Locale.ROOT);
                dist =
                        askedOwnerLow == null
                                ? distance(askedTypeLow, simpleLow)
                                : Math.min(
                                        distance(askedTypeLow, simpleLow),
                                        distance(askedOwnerLow, simpleLow));
            } else if (!s.type()
                    && !ctor
                    && askedMemberLow != null
                    && smallDistance(askedMemberLow, s.member())) {
                tier = 4;
                dist = distance(askedMemberLow, s.member().toLowerCase(Locale.ROOT));
            } else if (s.type()
                    && askedType.length() >= 3
                    && s.simple().toLowerCase(Locale.ROOT).contains(askedTypeLow)) {
                tier = 5;
            }
            if (tier > 0) {
                picks.add(new Pick(s, tier, rank, dist, shared));
            }
        }
        picks.sort(
                Comparator.comparingInt(Pick::tier)
                        .thenComparingInt(Pick::rank)
                        .thenComparing(Comparator.comparingInt(Pick::shared).reversed())
                        .thenComparingInt(Pick::distance)
                        .thenComparing(p -> p.s().name())
                        .thenComparing(p -> p.s().file())
                        .thenComparingInt(p -> p.s().line()));
        List<Pick> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Pick p : picks) {
            String key = p.s().name() + "|" + p.s().file() + "|" + p.s().line();
            if (seen.add(key)) {
                out.add(p);
                if (out.size() == 5) {
                    break;
                }
            }
        }
        return out;
    }

    /**
     * The routes closest to a path that is none: the same path first, then those that share its
     * first segments.
     */
    private List<Pick> nearRoutes(String verb, String path) {
        String[] asked = segments(path);
        List<Pick> picks = new ArrayList<>();
        for (Route r : index.routes()) {
            String[] is = segments(r.path());
            int shared = 0;
            while (shared < Math.min(asked.length, is.length)
                    && sameSegment(asked[shared], is[shared])) {
                shared++;
            }
            if (shared < Math.min(2, asked.length)) {
                continue;
            }
            int apart = asked.length + is.length - 2 * shared;
            Suggestion s =
                    new Suggestion(
                            r.verb() + " " + r.path(),
                            r.file(),
                            r.line(),
                            false,
                            "",
                            null,
                            null,
                            null);
            picks.add(
                    new Pick(
                            s,
                            apart,
                            r.verb().equals(verb) ? 0 : 1,
                            distance(path, r.path()),
                            shared));
        }
        picks.sort(
                Comparator.comparingInt(Pick::tier)
                        .thenComparingInt(Pick::distance)
                        .thenComparingInt(Pick::rank)
                        .thenComparing(p -> p.s().name())
                        .thenComparing(p -> p.s().file()));
        return picks.size() > 5 ? List.copyOf(picks.subList(0, 5)) : picks;
    }

    private static String[] segments(String path) {
        String bare = path.startsWith("/") ? path.substring(1) : path;
        // regex: splits a route path
        return bare.split("/");
    }

    private static boolean sameSegment(String asked, String is) {
        return is.startsWith("{")
                || asked.startsWith("{")
                || smallDistance(asked.toLowerCase(Locale.ROOT), is);
    }

    private static boolean ownerMatches(Suggestion s, String owner) {
        if (owner == null || s.ownerFqn() == null) {
            return false;
        }
        return s.ownerFqn().equals(owner)
                || s.ownerFqn().endsWith("." + owner)
                || s.owner().equals(owner)
                || s.owner().endsWith("." + owner);
    }

    /** Two type names share a camel-case word, or one is a small edit from the other. */
    private static boolean relatedOwner(String asked, String candidate) {
        if (asked == null || candidate == null) {
            return false;
        }
        if (asked.equalsIgnoreCase(candidate) || sharedWords(asked, candidate) > 0) {
            return true;
        }
        return smallDistance(asked.toLowerCase(Locale.ROOT), candidate);
    }

    private static int sharedWords(String a, String b) {
        if (a == null || b == null) {
            return 0;
        }
        Set<String> words = camelWords(a);
        words.retainAll(camelWords(b));
        return words.size();
    }

    private static Set<String> camelWords(String simple) {
        Set<String> out = new HashSet<>();
        int start = 0;
        for (int i = 1; i < simple.length(); i++) {
            char prev = simple.charAt(i - 1);
            char cur = simple.charAt(i);
            boolean boundary =
                    Character.isUpperCase(cur)
                            && (Character.isLowerCase(prev)
                                    || (i + 1 < simple.length()
                                            && Character.isLowerCase(simple.charAt(i + 1))));
            if (boundary) {
                out.add(simple.substring(start, i).toLowerCase(Locale.ROOT));
                start = i;
            }
        }
        if (start < simple.length()) {
            out.add(simple.substring(start).toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static boolean smallDistance(String askedLow, String name) {
        if (askedLow == null) {
            return false;
        }
        String low = name.toLowerCase(Locale.ROOT);
        int limit = Math.min(askedLow.length(), low.length()) <= 3 ? 1 : 2;
        return distance(askedLow, low) <= limit;
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] swap = prev;
            prev = cur;
            cur = swap;
        }
        return prev[b.length()];
    }

    // ---- callers

    List<Hit> directCallers(List<FMethod> targets) {
        return callersIn(targets, index::sites);
    }

    /** Callers in test code: kept apart from the production rows and counts. */
    List<Hit> testCallers(List<FMethod> targets) {
        return callersIn(targets, index::testSites);
    }

    private List<Hit> callersIn(List<FMethod> targets, Function<String, List<Site>> sitesOf) {
        Set<String> names = new TreeSet<>();
        targets.forEach(m -> names.add(m.name));
        List<Hit> hits = new ArrayList<>();
        for (String name : names) {
            for (Site s : sitesOf.apply(name)) {
                reaching(s, typing.resolve(s), targets).ifPresent(hits::add);
            }
        }
        return byPosition(hits, h -> h.site().ctx.file.path, h -> h.site().line);
    }

    /** The hit when a candidate is a target or an overload of one that the site binds to. */
    private Optional<Hit> reaching(Site s, ReceiverTyping.Res r, List<FMethod> targets) {
        for (FMethod t : targets) {
            if (typing.wiredElsewhere(s, t)) {
                continue;
            }
            boolean near =
                    r.candidates().stream()
                            .anyMatch(c ->
                                    (typing.reaches(c, t) && typing.dispatchesTo(s, c, t))
                                            || typing.overloadOf(c, t));
            // a reference names every overload: what it is handed decides among them
            near |=
                    s.methodRef
                            && r.candidates().stream()
                                    .anyMatch(c -> c.owner == t.owner && c.name.equals(t.name));
            ReceiverTyping.Bound b = near ? typing.bindOverload(s, t, targets) : null;
            if (b != null && b.binds()) {
                return Optional.of(new Hit(s, r, b.tag()));
            }
        }
        return Optional.empty();
    }

    /** Sorts by file path, then line: the one order every row list uses. */
    static <T> List<T> byPosition(List<T> rows, Function<T, String> file, ToIntFunction<T> line) {
        List<T> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparing(file).thenComparingInt(line));
        return sorted;
    }

    /** One caller is sure when its site has one candidate and a known receiver. */
    static boolean sure(ReceiverTyping.Res r) {
        return r.candidates().size() == 1 && !r.how().isEmpty();
    }

    // ---- row text

    static String rel(String path) {
        return path.replace('\\', '/');
    }

    static String where(Site s) {
        return rel(s.ctx.file.path) + ":" + s.line;
    }

    /** The method of a context shown by its display, else the type that holds the initializer. */
    static String who(Ctx ctx) {
        return ctx.method != null ? ctx.method.display() : ctx.type.display();
    }

    /** A row: {@code file:line subject [tags]}, two-space indented. */
    static String row(String file, int line, String subject, String... tags) {
        return "  " + rel(file) + ":" + line + "  " + subject + tags(tags);
    }

    static String row(Site s, String subject, String... tags) {
        return row(s.ctx.file.path, s.line, subject, tags);
    }

    /** One {@code target} line for a resolved thing. */
    static String targetRow(String subject, String file, int line) {
        return "target  " + subject + "  " + rel(file) + ":" + line + "\n";
    }

    /**
     * The target lines of resolved methods: only when the text typed differs or several matched.
     */
    static String methodTargets(String typed, List<FMethod> methods) {
        // one method, named as typed (parameters left out is still the same name)
        String shown = methods.get(0).display();
        String bare = typed.replace(" ", "");
        if (methods.size() == 1 && (shown.equals(bare) || shown.startsWith(bare + "("))) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        methods.forEach(m -> out.append(targetRow(m.display(), m.owner.file.path, m.line)));
        return out.toString();
    }

    /** The other lines of an xN row, at most five, then the count left. */
    static String also(List<Integer> other) {
        if (other == null || other.isEmpty()) {
            return null;
        }
        StringBuilder out = new StringBuilder("also ");
        int shown = Math.min(5, other.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(':').append(other.get(i));
        }
        if (other.size() > shown) {
            out.append(", +").append(other.size() - shown);
        }
        return out.toString();
    }

    /** The bracket of the non-empty tags, or nothing when there are none. */
    static String tags(String... parts) {
        String joined = joinTags(parts);
        return joined.isEmpty() ? "" : "  [" + joined + "]";
    }

    /** The non-empty tags, joined. */
    static String joinTags(String... parts) {
        return Arrays.stream(parts)
                .filter(p -> p != null && !p.isEmpty())
                .collect(Collectors.joining("; "));
    }

    // ---- types, routes, config

    /** The written names, in project or in test code, that resolve to one of the types. */
    List<TypeUse> typeUses(List<FType> types, String simple, boolean test) {
        List<TypeUse> rows =
                (test ? index.testTypeUses(simple) : index.typeUses(simple))
                        .stream()
                                .filter(u ->
                                        typing.typesNamed(u).stream().anyMatch(types::contains))
                                .toList();
        return byPosition(rows, u -> u.ctx().file.path, TypeUse::line);
    }

    List<Route> routesMatching(String substring) {
        return index.routes().stream()
                .filter(r -> r.path().contains(substring))
                .sorted(
                        Comparator.comparing(Route::path)
                                .thenComparing(Route::verb)
                                .thenComparing(Route::file)
                                .thenComparingInt(Route::line))
                .toList();
    }

    static String handlerText(Route r) {
        if (r.handler() != null) {
            return r.owner() + "." + r.handler();
        }
        if (r.functional() && r.endLine() > 0) {
            return "(lambda in " + r.owner() + "." + r.enclosing() + ")";
        }
        return null;
    }

    /** Whether the route's handler is the method, or its lambda holds the line in the method. */
    static boolean handles(Route r, FMethod by, int line) {
        if (!r.owner().equals(by.owner.display()) && !r.owner().endsWith("." + by.owner.simple)) {
            return false;
        }
        if (r.handler() != null) {
            return r.handler().equals(by.name)
                    && (r.recv() == null || r.recv().equals(by.owner.simple));
        }
        return r.enclosing().equals(by.name) && line >= r.line() && line <= r.endLine();
    }

    /** The route rows a {@code VERB /path} target names. */
    List<Route> routesAt(String target) {
        int space = target.indexOf(' ');
        String http = target.substring(0, space);
        String path = target.substring(space + 1).trim();
        return index.routes().stream()
                .filter(r -> r.verb().equals(http) && r.path().equals(path))
                .sorted(Comparator.comparing(Route::file).thenComparingInt(Route::line))
                .toList();
    }

    /** The target lines of routes: the handler method, or the route's own cite for a lambda. */
    String routeTargets(List<Route> routes) {
        StringBuilder out = new StringBuilder();
        for (Route r : routes) {
            List<FMethod> ms =
                    r.handler() == null ? List.of() : findMethods(r.owner() + "." + r.handler());
            if (ms.isEmpty()) {
                String handler = handlerText(r);
                out.append(
                        targetRow(
                                handler == null ? r.verb() + " " + r.path() : handler,
                                r.file(),
                                r.line()));
            }
            ms.forEach(m -> out.append(targetRow(m.display(), m.owner.file.path, m.line)));
        }
        return out.toString();
    }

    /** The rows of a config key: the fields bound to it, then its lines in the config files. */
    List<String> configRows(String key) {
        List<String> rows = new ArrayList<>();
        for (ConfigKeys.Bound b : config.boundTo(key)) {
            rows.add(row(b.owner().file.path, b.bind().line(), boundName(b)));
        }
        config.linesOf(key).forEach(l -> rows.add(row(l.file(), l.line(), key)));
        return rows;
    }

    /** What a key is bound to: a field, a method that reads it, or the type its condition is on. */
    static String boundName(ConfigKeys.Bound b) {
        String owner = b.owner().display();
        return b.bind().field().equals(b.owner().simple) ? owner : owner + "." + b.bind().field();
    }

    /** The fields bound to a key. */
    List<Member> boundMembers(String key) {
        return config.boundTo(key).stream()
                .filter(b -> b.owner().member(b.bind().field()) != null)
                .map(b -> new Member(b.owner(), b.owner().member(b.bind().field())))
                .toList();
    }

    /** The accessors of the fields bound to a key. */
    List<FMethod> accessors(String key) {
        List<FMethod> accessors = new ArrayList<>();
        config.boundTo(key).forEach(b -> accessors.addAll(config.accessors(b)));
        return accessors;
    }
}
