package com.dragonsoftworks.javablaze.index;

import com.dragonsoftworks.javablaze.index.ReceiverTyping.Res;
import com.dragonsoftworks.javablaze.model.Access;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;
import com.dragonsoftworks.javablaze.model.Site;
import com.dragonsoftworks.javablaze.model.TExpr;
import com.dragonsoftworks.javablaze.model.TExpr.FieldOf;
import com.dragonsoftworks.javablaze.model.TExpr.Name;
import com.dragonsoftworks.javablaze.model.TExpr.QName;
import com.dragonsoftworks.javablaze.model.TExpr.This;
import com.dragonsoftworks.javablaze.rules.support.Names;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** The last resort for an untyped receiver: a guess from names alone. */
final class NameGuess {

    private final SourceIndex index;
    private final MethodSearch methods;
    private final TypeScope scope;

    NameGuess(SourceIndex index, MethodSearch methods, TypeScope scope) {
        this.index = Objects.requireNonNull(index);
        this.methods = Objects.requireNonNull(methods);
        this.scope = Objects.requireNonNull(scope);
    }

    private static final Set<String> JAVA_STD_METHODS =
            Names.words(
                    "equals hashCode toString getClass compareTo get put add remove contains"
                        + " containsKey containsValue size isEmpty clear iterator hasNext next"
                        + " stream forEach keySet values entrySet addAll removeAll putAll"
                        + " putIfAbsent getOrDefault computeIfAbsent indexOf toArray subList length"
                        + " charAt substring trim split startsWith endsWith equalsIgnoreCase"
                        + " toLowerCase toUpperCase replace format valueOf map filter orElse"
                        + " orElseGet orElseThrow ifPresent isPresent collect findFirst anyMatch"
                        + " allMatch postDelayed removeCallbacks obtainMessage getResources"
                        + " getSystemService findViewById setVisibility startActivity");

    static String recvText(TExpr e) {
        if (e instanceof Name n) {
            return n.id();
        }
        if (e instanceof QName q) {
            return String.join(".", q.ids());
        }
        if (e instanceof This) {
            return "this";
        }
        if (e instanceof FieldOf f) {
            String r = recvText(f.recv());
            return r == null ? null : r + "." + f.field();
        }
        return null;
    }

    /** receiverLink: last link, or the one before an UPPER_CASE constant. */
    private static String link(String recv) {
        String[] links = recv.split("\\.");
        String last = links[links.length - 1];
        // regex: constant-name test
        return links.length > 1 && last.matches("[A-Z][A-Z0-9_]+") ? links[links.length - 2] : last;
    }

    /** Camel-case words of a name, as in the receiver-word match. */
    private static List<String> camel(String str) {
        // regex: camel-case word split
        String x =
                str.replaceAll("([a-z])([A-Z])", "$1 $2")
                        .replaceAll("([A-Z]+)([A-Z][a-z])", "$1 $2");
        List<String> out = new ArrayList<>();
        for (String w : x.split("[\\s._:/\\\\]+")) {
            if (w.length() > 1) {
                out.add(w);
            }
        }
        return out;
    }

    private static String flat(String w) {
        // regex: strip non-alphanumerics and trailing digits
        return w.replaceAll("[^A-Za-z0-9]", "").replaceAll("\\d+$", "").toLowerCase(Locale.ROOT);
    }

    /** The qualified-name owner path, joined with spaces for word splitting. */
    private static String ownerPath(FType t) {
        StringBuilder b = new StringBuilder(t.simple);
        for (FType o = t.outer; o != null; o = o.outer) {
            b.insert(0, o.simple + "::");
        }
        return t.file.pkg + "::" + b;
    }

    /** sharesReceiverWord via receiverNamesOwner (Java). */
    private static boolean namesOwner(String recv, FMethod m) {
        String last = Names.simple(recv);
        if (flat(last).equals(flat(m.owner.simple))) {
            return true;
        }
        Set<String> owner = new LinkedHashSet<>();
        for (String w : camel(ownerPath(m.owner))) {
            String f = flat(w);
            if (f.length() > 2) {
                owner.add(f);
            }
        }
        for (String w : camel(recv)) {
            if (owner.contains(flat(w))) {
                return true;
            }
        }
        return false;
    }

    private final Map<FFile, Boolean> testMemo = new IdentityHashMap<>();

    /** A file that reads as a test (name or folder). */
    boolean testFile(FFile f) {
        return testMemo.computeIfAbsent(f, k -> Sources.readsAsTestPath(k.path.replace('\\', '/')));
    }

    private static boolean anon(FType t) {
        for (FType x = t; x != null; x = x.outer) {
            if (x.simple.startsWith("<anon")) {
                return true;
            }
        }
        return false;
    }

    private static FType outermost(FType t) {
        if (t == null) {
            return null;
        }
        while (t.outer != null) {
            t = t.outer;
        }
        return t;
    }

    private static boolean sameOutermost(FType site, FType owner) {
        return outermost(site) != null && outermost(site) == outermost(owner);
    }

    private static boolean samePackage(FType owner, FFile file) {
        return owner != null && owner.file != null && owner.file.pkg.equals(file.pkg);
    }

    private boolean subtype(FType site, FType owner) {
        return site != null && owner != null && scope.isSubtype(site, owner);
    }

    /** True when a site in {@code s} can access a member declared with {@code access} in owner. */
    private boolean memberReachable(Access access, FType owner, Site s) {
        if (access == null) {
            return true;
        }
        FType site = s.ctx.type;
        return switch (access) {
            case PUBLIC -> true;
            case PRIVATE -> sameOutermost(site, owner);
            case PACKAGE -> samePackage(owner, s.ctx.file);
            case PROTECTED -> samePackage(owner, s.ctx.file) || subtype(site, owner);
        };
    }

    /** True when a site in {@code s} can access the type itself. */
    private boolean typeAccessible(FType t, Site s) {
        Access access = t.access;
        if (access == null || access == Access.PUBLIC) {
            return true;
        }
        return switch (access) {
            case PUBLIC -> true;
            case PRIVATE -> sameOutermost(s.ctx.type, t);
            case PACKAGE -> samePackage(t, s.ctx.file);
            case PROTECTED ->
                    samePackage(t, s.ctx.file) || (t.outer != null && subtype(s.ctx.type, t.outer));
        };
    }

    /** True when every type enclosing the declaration is accessible from the site. */
    private boolean typeReachable(FType type, Site s) {
        for (FType t = type; t != null; t = t.outer) {
            if (!typeAccessible(t, s)) {
                return false;
            }
        }
        return true;
    }

    private boolean reachable(FMethod m, Site s) {
        return memberReachable(m.access, m.owner, s) && typeReachable(m.owner, s);
    }

    /**
     * Receiver not typed: a class named like the receiver, else the one reachable method of that
     * name.
     */
    Res byNameOnly(Site s, String recv) {
        FMethod viaType = recvNamedType(s, recv);
        if (viaType != null) {
            return CallTargets.one(viaType, ReceiverTyping.GUESS);
        }
        Res none = new Res(List.of(), ReceiverTyping.GUESS);
        List<FMethod> all = index.methodsByName.getOrDefault(s.name, List.of());
        if (recv == null) {
            return none;
        }
        if (!testFile(s.ctx.file)) {
            all = all.stream().filter(m -> !testFile(m.owner.file)).toList();
        }
        all = all.stream().filter(m -> reachable(m, s)).toList();
        if (all.size() != 1) {
            return none;
        }
        FMethod only = all.get(0);
        boolean std = JAVA_STD_METHODS.contains(s.name) && !"this".equals(recv);
        boolean hidden = anon(only.owner) && only.owner.file != s.ctx.file;
        boolean unrelated = std && !namesOwner(link(recv), only);
        boolean fits = only.arityFits(s.argc);
        return hidden || unrelated || !fits || only == s.ctx.method
                ? none
                : CallTargets.one(only, ReceiverTyping.GUESS);
    }

    /** A class named like the receiver (its first letter upper-cased) that has the method. */
    private FMethod recvNamedType(Site s, String recv) {
        if (recv == null || recv.isEmpty() || recv.contains(".")) {
            return null;
        }
        String cap = Character.toUpperCase(recv.charAt(0)) + recv.substring(1);
        if (cap.equals(recv)) {
            return null;
        }
        boolean prod = !testFile(s.ctx.file);
        List<FType> named = index.types(cap);
        // several types of that name: the receiver's name does not tell which
        for (FType t : named.size() == 1 ? named : List.<FType>of()) {
            FMethod m = reachableOnNamedType(t, s, prod);
            if (m != null) {
                return m;
            }
        }
        return null;
    }

    private FMethod reachableOnNamedType(FType t, Site s, boolean prod) {
        if ((anon(t) && t.file != s.ctx.file) || (prod && testFile(t.file))) {
            return null;
        }
        if (!typeReachable(t, s)) {
            return null;
        }
        FMethod m = methods.onType(t, s, 0);
        return m != null && reachable(m, s) ? m : null;
    }
}
