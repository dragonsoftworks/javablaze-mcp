package audit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/** Hits, wrong rows and missed uses of one group, and how many questions had a perfect answer. */
final class Score {

    private final String name;
    private final List<String> misses = new ArrayList<>();
    private int hit;
    private int wrong;
    private int missed;
    private int asked;
    private int perfect;

    Score(String name) {
        this.name = Objects.requireNonNull(name);
    }

    /** Counts one answer: {@code allowed} rows are neither wanted nor wrong. */
    void add(String question, Set<String> want, Set<String> allowed, Set<String> got) {
        asked++;
        Set<String> bad = new TreeSet<>(got);
        bad.removeAll(allowed);
        bad.removeAll(want);
        Set<String> gone = new TreeSet<>(want);
        gone.removeAll(got);
        hit += want.size() - gone.size();
        wrong += bad.size();
        missed += gone.size();
        if (bad.isEmpty() && gone.isEmpty()) {
            perfect++;
        }
        bad.forEach(b -> misses.add("  WRONG  " + question + "  ->  " + b));
        gone.forEach(g -> misses.add("  MISSED " + question + "  ->  " + g));
    }

    String name() {
        return name;
    }

    int asked() {
        return asked;
    }

    int perfect() {
        return perfect;
    }

    List<String> misses() {
        return misses;
    }

    double precision() {
        return share(wrong);
    }

    double recall() {
        return share(missed);
    }

    private double share(int bad) {
        return hit + bad == 0 ? 100 : 100.0 * hit / (hit + bad);
    }
}
