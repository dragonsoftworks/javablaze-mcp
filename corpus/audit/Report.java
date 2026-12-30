package audit;

import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;

/** Prints the groups whose name starts with {@code only}, each with a few of its misses. */
record Report(PrintStream out, int show, String only) {

    Report {
        Objects.requireNonNull(out);
    }

    void say(String format, Object... values) {
        out.println(String.format(Locale.ROOT, format, values));
    }

    void print(List<Score> scores) {
        for (Score s : scores) {
            if (s.asked() > 0 && s.name().startsWith(only)) {
                print(s);
            }
        }
    }

    private void print(Score s) {
        say(
                "%-24s precision %5.1f  recall %5.1f  perfect answers %5.1f%% of %d",
                s.name(), s.precision(), s.recall(), 100.0 * s.perfect() / s.asked(), s.asked());
        List<String> misses = new ArrayList<>(s.misses());
        Collections.shuffle(misses, new Random(7));
        misses.stream().limit(show).forEach(out::println);
    }
}
