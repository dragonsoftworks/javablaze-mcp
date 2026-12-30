package com.dragonsoftworks.javablaze.verbs;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** How near two written names are: edits apart, and camel-case words in common. */
final class NameDistance {

    private NameDistance() {}

    /** Two type names share a camel-case word, or one is a small edit from the other. */
    static boolean relatedOwner(String asked, String candidate) {
        if (asked == null || candidate == null) {
            return false;
        }
        if (asked.equalsIgnoreCase(candidate) || sharedWords(asked, candidate) > 0) {
            return true;
        }
        return smallDistance(asked.toLowerCase(Locale.ROOT), candidate);
    }

    static int sharedWords(String a, String b) {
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
            if (boundary(simple, i)) {
                out.add(simple.substring(start, i).toLowerCase(Locale.ROOT));
                start = i;
            }
        }
        if (start < simple.length()) {
            out.add(simple.substring(start).toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static boolean boundary(String simple, int i) {
        char prev = simple.charAt(i - 1);
        return Character.isUpperCase(simple.charAt(i))
                && (Character.isLowerCase(prev)
                        || (i + 1 < simple.length()
                                && Character.isLowerCase(simple.charAt(i + 1))));
    }

    static boolean smallDistance(String askedLow, String name) {
        if (askedLow == null) {
            return false;
        }
        String low = name.toLowerCase(Locale.ROOT);
        int limit = Math.min(askedLow.length(), low.length()) <= 3 ? 1 : 2;
        // names whose lengths differ by more are further apart; asked for every name of a project
        return Math.abs(askedLow.length() - low.length()) <= limit
                && distance(askedLow, low) <= limit;
    }

    static int distance(String a, String b) {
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
}
