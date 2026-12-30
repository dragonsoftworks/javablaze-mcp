package com.dragonsoftworks.javablaze.verbs;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/** Ranks the real names by how likely each is what a misspelled type or member name meant. */
final class NameRanking {

    private final AskedName asked;

    NameRanking(AskedName asked) {
        this.asked = Objects.requireNonNull(asked);
    }

    /** The closest names, each place once. */
    List<Pick> closest(List<Suggestion> all) {
        List<Pick> picks = new ArrayList<>();
        for (Suggestion s : all) {
            Pick pick = comparable(s) ? pick(s) : null;
            if (pick != null) {
                picks.add(pick);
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
            // a record component and its accessor are one place
            String key = p.s().name().replace("()", "") + "|" + p.s().file() + "|" + p.s().line();
            if (seen.add(key)) {
                out.add(p);
                if (out.size() == Pick.SHOWN) {
                    break;
                }
            }
        }
        return out;
    }

    /**
     * A suggestion never answers for the name asked or for the asked type itself, and a member of
     * an unrelated type is no suggestion.
     */
    private boolean comparable(Suggestion s) {
        if (s.name().equals(asked.text())) {
            return false;
        }
        if (s.type()) {
            return !(asked.typeExists() && asked.typeNames().contains(s.name()));
        }
        return s.ownedBy(asked.owner())
                || asked.ownerSimple() == null
                || NameDistance.relatedOwner(asked.ownerSimple(), s.simple());
    }

    private Pick pick(Suggestion s) {
        return s.type() ? typePick(s) : memberPick(s);
    }

    private Pick typePick(Suggestion s) {
        if (s.simple().equalsIgnoreCase(asked.type())
                || s.simple().equalsIgnoreCase(asked.headSimple())
                || s.name().equalsIgnoreCase(asked.head())) {
            return new Pick(s, 3, 0, 0, 0);
        }
        String ownerLow = asked.ownerLow();
        String simpleLow = s.simple().toLowerCase(Locale.ROOT);
        if (NameDistance.smallDistance(asked.typeLow(), s.simple())
                || NameDistance.smallDistance(ownerLow, s.simple())) {
            int dist = NameDistance.distance(asked.typeLow(), simpleLow);
            if (ownerLow != null) {
                dist = Math.min(dist, NameDistance.distance(ownerLow, simpleLow));
            }
            return new Pick(s, 4, 0, dist, 0);
        }
        boolean contains = asked.type().length() >= 3 && simpleLow.contains(asked.typeLow());
        return contains ? new Pick(s, 5, 0, 0, 0) : null;
    }

    private Pick memberPick(Suggestion s) {
        boolean ctor = "<init>".equals(s.member());
        boolean ownerSame = s.ownedBy(asked.owner());
        if (asked.member() != null && asked.member().equals(s.member())) {
            return ctor && !ownerSame ? null : sameMember(s, ownerSame);
        }
        if (asked.bare() != null && s.member().equalsIgnoreCase(asked.bare())) {
            return new Pick(s, s.member().equals(asked.bare()) ? 1 : 4, 0, 0, 0);
        }
        if (ctor) {
            boolean named = asked.hasParameters() && s.ownedBy(asked.head());
            return named ? new Pick(s, 1, 0, 0, 0) : null;
        }
        return nearMember(s, ownerSame && asked.typeExists());
    }

    private Pick sameMember(Suggestion s, boolean ownerSame) {
        if (ownerSame) {
            return new Pick(s, 1, 0, 0, 0);
        }
        int shared = NameDistance.sharedWords(asked.ownerSimple(), s.simple());
        int dist = NameDistance.distance(asked.ownerLow(), s.simple().toLowerCase(Locale.ROOT));
        return new Pick(s, 1, 1, dist, shared);
    }

    /** A member whose name differs in case or by a small edit; the asked type's own come first. */
    private Pick nearMember(Suggestion s, boolean own) {
        String memberLow = asked.memberLow();
        if (memberLow == null) {
            return null;
        }
        boolean sameIgnoringCase = s.member().equalsIgnoreCase(memberLow);
        boolean near = NameDistance.smallDistance(memberLow, s.member());
        String is = s.member().toLowerCase(Locale.ROOT);
        if (own && !sameIgnoringCase && !near && partOf(memberLow, is)) {
            return new Pick(s, 2, 2, NameDistance.distance(memberLow, is), 0);
        }
        if (!sameIgnoringCase && !near) {
            return null;
        }
        int dist = NameDistance.distance(memberLow, is);
        if (own) {
            return new Pick(s, 2, s.member().equalsIgnoreCase(asked.member()) ? 0 : 1, dist, 0);
        }
        return sameIgnoringCase ? new Pick(s, 3, 0, 0, 0) : new Pick(s, 4, 0, dist, 0);
    }

    /** Whether one of the names is part of the other, as ship is of shipOrder. */
    private static boolean partOf(String asked, String is) {
        return Math.min(asked.length(), is.length()) >= 3
                && (asked.contains(is) || is.contains(asked));
    }
}
