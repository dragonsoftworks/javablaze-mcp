package audit;

import com.sun.source.tree.CompilationUnitTree;
import com.sun.source.util.JavacTask;
import com.sun.source.util.Trees;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

/** Runs javac over the sources and keeps what it resolved. */
final class Javac {

    private Javac() {}

    static Truth read(Path root, List<String> files, String classpath, Report report)
            throws IOException {
        // annotation processors write files: they go to a folder of their own, not the working one
        Path generated = Files.createTempDirectory("javablaze-audit-");
        try {
            return read(root, files, classpath, generated, report);
        } finally {
            delete(generated);
        }
    }

    private static void delete(Path dir) throws IOException {
        try (Stream<Path> all = Files.walk(dir)) {
            for (Path p : all.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static Truth read(
            Path root, List<String> files, String classpath, Path generated, Report report)
            throws IOException {
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> problems = new DiagnosticCollector<>();
        List<String> options =
                List.of(
                        "-classpath",
                        classpath,
                        "-d",
                        generated.toString(),
                        "-Xmaxerrs",
                        "100000",
                        "-parameters",
                        "-XDshould-stop.ifError=FLOW",
                        classpath.contains("/lombok/") ? "-proc:full" : "-proc:none");
        try (StandardJavaFileManager fm = javac.getStandardFileManager(null, null, null)) {
            Iterable<? extends JavaFileObject> sources =
                    fm.getJavaFileObjectsFromPaths(files.stream().map(root::resolve).toList());
            if (!(javac.getTask(null, fm, problems, options, null, sources)
                    instanceof JavacTask task)) {
                throw new IllegalStateException("the system compiler is not javac");
            }
            List<CompilationUnitTree> units = new ArrayList<>();
            task.parse().forEach(units::add);
            task.analyze();
            tell(problems, report);
            return resolved(root, task, units);
        }
    }

    private static void tell(DiagnosticCollector<JavaFileObject> problems, Report report) {
        List<String> errors =
                problems.getDiagnostics().stream()
                        .filter(d -> d.getKind() == Diagnostic.Kind.ERROR)
                        .map(d -> d.toString().lines().findFirst().orElse(""))
                        .toList();
        report.say("javac errors: %d", errors.size());
        errors.stream().limit(report.show() > 0 ? 5 : 0).forEach(e -> report.say("  %s", e));
    }

    private static Truth resolved(Path root, JavacTask task, List<CompilationUnitTree> units)
            throws IOException {
        Truth truth = new Truth(task.getTypes(), task.getElements());
        List<Unit> all = new ArrayList<>();
        for (CompilationUnitTree cu : units) {
            String file = root.relativize(Path.of(cu.getSourceFile().toUri())).toString();
            String text = cu.getSourceFile().getCharContent(true).toString();
            all.add(new Unit(Trees.instance(task), task.getElements(), cu, file, text));
        }
        all.forEach(u -> new Declare(truth, u).scan(u.tree(), null));
        all.forEach(u -> new Collect(truth, u).scan(u.tree(), null));
        truth.relate();
        return truth;
    }
}
