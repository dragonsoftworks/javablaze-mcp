package com.dragonsoftworks.javablaze.score;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** True, false and missed rows of one verb, summed over its queries. */
final class Tally {

    private static final int MISSES_KEPT = 5;

    int tp;
    int fp;
    int fn;
    final List<String> misses = new ArrayList<>();
    final List<String> extras = new ArrayList<>();
    private static final boolean ALL = Boolean.getBoolean("corpus.extras");

    /** {@code -Dcorpus.misses=all} keeps every miss, not the first few. */
    private static final boolean ALL_MISSES = "all".equals(System.getProperty("corpus.misses"));

    /**
     * Matches oracle against source-index rows by {@code file:line}; a row may sit {@code tol}
     * lines off.
     */
    void add(String query, Set<String> oracle, Set<String> ours, int tol) {
        Set<String> rest = new TreeSet<>(ours);
        for (String key : new TreeSet<>(oracle)) {
            if (take(rest, key, tol)) {
                tp++;
            } else {
                fn++;
                if (ALL || ALL_MISSES || misses.size() < MISSES_KEPT) {
                    misses.add(query + " " + key);
                }
            }
        }
        fp += rest.size();
        if (ALL) {
            rest.forEach(k -> extras.add(query + " " + k));
        }
    }

    /** Matches by exact name, no position. */
    void addNames(String query, Set<String> oracle, Set<String> ours) {
        for (String name : oracle) {
            if (ours.contains(name)) {
                tp++;
            } else {
                fn++;
                if (ALL || ALL_MISSES || misses.size() < MISSES_KEPT) {
                    misses.add(query + " " + name);
                }
            }
        }
        ours.stream()
                .filter(n -> !oracle.contains(n))
                .forEach(n -> {
                    fp++;
                    if (ALL) {
                        extras.add(query + " " + n);
                    }
                });
    }

    private static boolean take(Set<String> rest, String key, int tol) {
        int colon = key.lastIndexOf(':');
        String file = key.substring(0, colon);
        int line = Integer.parseInt(key.substring(colon + 1));
        for (int d = 0; d <= tol; d++) {
            if (rest.remove(file + ":" + (line + d))
                    || (d > 0 && rest.remove(file + ":" + (line - d)))) {
                return true;
            }
        }
        return false;
    }

    void add(Tally other) {
        tp += other.tp;
        fp += other.fp;
        fn += other.fn;
    }

    /** Truth has no rows: precision and recall are undefined, the group is not scored. */
    boolean undefined() {
        return tp + fn == 0;
    }

    double precision() {
        return pct(tp, tp + fp);
    }

    double recall() {
        return pct(tp, tp + fn);
    }

    /** F1 in percent: one number for both; 100 when nothing was asked and nothing found. */
    double total() {
        return pct(2 * tp, 2 * tp + fp + fn);
    }

    private static double pct(int part, int whole) {
        return whole == 0 ? 100.0 : Math.round(1000.0 * part / whole) / 10.0;
    }
}
