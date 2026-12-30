package audit;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.verbs.Grammar;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Scores javablaze on one checkout against javac, which resolves every name with the full class
 * path.
 *
 * <p>java -cp javablaze-mcp.jar corpus/audit/Audit.java ROOT CLASSPATH_FILE [misses per group]
 * [group]
 *
 * <p>A use counts by the declaration around it, so several uses in one method are one row. Only
 * files git tracks are scored. Precision: rows javac confirms. Recall: uses javac knows that have a
 * row.
 */
public final class Audit {

    private Audit() {}

    public static void main(String[] args) throws IOException, InterruptedException {
        Path root = Path.of(args[0]).toRealPath();
        int show = args.length > 2 ? Integer.parseInt(args[2]) : 0;
        String only = args.length > 3 ? args[3] : "";
        Report report = new Report(System.out, show, only);
        List<String> files = tracked(root);
        Truth truth = Javac.read(root, files, Files.readString(Path.of(args[1])).strip(), report);
        long start = System.nanoTime();
        Grammar grammar = new Grammar(SourceIndex.build(root, 4));
        report.say(
                "%s: %d files, index %d ms",
                root.getFileName(), files.size(), (System.nanoTime() - start) / 1_000_000);
        Answers answers = new Answers(grammar, truth, files);
        MethodUses methods = new MethodUses(truth, answers);
        report.print(methods.score());
        report.print(new FieldUses(truth, answers).score());
        report.print(new TypeUses(truth, answers).score());
        report.print(new CallLists(truth, answers).score());
        report.print(new Places(root, truth, answers).source());
        report.print(new ConfigKeys(truth, answers).score());
        report.print(new Places(root, truth, answers).search());
        report.print(new EntryPoints(truth, answers).score());
    }

    private static List<String> tracked(Path root) throws IOException {
        Process git =
                new ProcessBuilder("git", "-C", root.toString(), "ls-files", "*.java").start();
        return git.inputReader()
                .lines()
                .filter(f -> !f.endsWith("-info.java") && !f.startsWith("testdata/"))
                .filter(f -> Files.exists(root.resolve(f)))
                .toList();
    }
}
