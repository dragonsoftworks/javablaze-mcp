package audit;

import com.dragonsoftworks.javablaze.verbs.Grammar;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Asks javablaze and reads its rows. */
final class Answers {

    // regex: the line that names the file of the rows under it, and a row under it
    private static final Pattern FILE = Pattern.compile("^  (\\S+)$");
    private static final Pattern UNDER = Pattern.compile("^    :(\\d+)  (.*)$");
    // regex: a row "  file:line  text", and a method "Owner.name(params)" in a row
    private static final Pattern ROW = Pattern.compile("^  (\\S+):(\\d+)  (.*)$");
    private static final Pattern CALLED =
            Pattern.compile("([\\w$.]+\\.(?:<init>|[\\w$]+))\\(([^()]*)\\)");
    private static final int MAX_PAGES = 60;

    record Row(String file, int line, String text) {

        String place() {
            return file + ":" + line;
        }
    }

    private final Grammar grammar;
    private final Truth truth;
    private final Set<String> known;

    Answers(Grammar grammar, Truth truth, List<String> files) {
        this.grammar = Objects.requireNonNull(grammar);
        this.truth = Objects.requireNonNull(truth);
        this.known = Set.copyOf(files);
    }

    /** One question in n, by the hash of its text, so that a run stays short and repeatable. */
    static boolean sampled(String question, int total, int most) {
        return total <= most || Math.floorMod(question.hashCode() * 31, total) < most;
    }

    String text(String question) {
        return grammar.answer(question);
    }

    /** The rows of an answer over all its pages. */
    List<Row> rows(String question) {
        List<Row> rows = new ArrayList<>();
        boolean more = true;
        for (int page = 1; more && page < MAX_PAGES; page++) {
            String reply = grammar.answer(question + (page > 1 ? " page " + page : ""));
            String file = "";
            boolean tests = false;
            for (String l : reply.split("\n")) {
                // the tests below the users only reach the target through other code
                tests = l.startsWith("tests (") || tests && !l.startsWith("== ");
                if (tests) {
                    continue;
                }
                Matcher m = ROW.matcher(l);
                Matcher named = FILE.matcher(l);
                Matcher under = UNDER.matcher(l);
                if (m.matches()) {
                    rows.add(new Row(m.group(1), Integer.parseInt(m.group(2)), m.group(3)));
                } else if (named.matches()) {
                    file = named.group(1);
                } else if (under.matches()) {
                    rows.add(new Row(file, Integer.parseInt(under.group(1)), under.group(2)));
                }
            }
            more = reply.contains("more (page");
        }
        return rows;
    }

    /** The rows in files javac read. */
    List<Row> javaRows(String question) {
        return rows(question).stream().filter(r -> known.contains(r.file())).toList();
    }

    /** The declarations around the rows of an answer. */
    Set<String> keys(String question) {
        return javaRows(question).stream()
                .map(r -> truth.around(r.file(), r.line()))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** The methods a {@code calls} answer names, as {@code Owner.name/parameters}. */
    Set<String> called(String question) {
        Set<String> out = new TreeSet<>();
        for (Row r : rows(question)) {
            Matcher m = CALLED.matcher(r.text());
            while (m.find()) {
                String params = m.group(2).strip();
                out.add(m.group(1) + "/" + (params.isEmpty() ? 0 : params.split(",").length));
            }
        }
        return out;
    }
}
