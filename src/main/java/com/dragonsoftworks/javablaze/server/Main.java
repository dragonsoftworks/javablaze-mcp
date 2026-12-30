package com.dragonsoftworks.javablaze.server;

import java.io.PrintStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.OptionalInt;

/** The command line: {@code ask --source <root> [--timing] <question>}, {@code mcp [<dir>]}. */
public final class Main {

    static final String USAGE =
            "usage: javablaze-mcp --version\n"
                    + "       javablaze-mcp --help\n"
                    + "       javablaze-mcp ask --source <root> [--timing] <question>\n"
                    + "       javablaze-mcp mcp [<dir>]\n";

    private Main() {}

    public static void main(String[] args) {
        OptionalInt status = run(List.of(args), System.out, System.err);
        status.ifPresent(System::exit);
    }

    /** Runs one command line; the exit status, or empty while the server keeps the process. */
    static OptionalInt run(List<String> args, PrintStream out, PrintStream err) {
        if (args.size() == 1 && "--version".equals(args.get(0))) {
            out.println("javablaze-mcp " + Version.NUMBER);
        } else if (args.size() == 1 && "--help".equals(args.get(0))) {
            out.print(USAGE);
        } else if (!args.isEmpty() && "ask".equals(args.get(0))) {
            return OptionalInt.of(ask(args.subList(1, args.size()), out, err));
        } else if (!args.isEmpty() && args.size() <= 2 && "mcp".equals(args.get(0))) {
            Path dir = args.size() == 2 ? Paths.get(args.get(1)).toAbsolutePath() : null;
            McpStdio.serve(new Session(), dir, System.in, out);
        } else {
            return OptionalInt.of(usage(err));
        }
        return OptionalInt.empty();
    }

    private static int usage(PrintStream err) {
        err.print(USAGE);
        return 2;
    }

    private static int ask(List<String> args, PrintStream out, PrintStream err) {
        boolean timing = args.contains("--timing");
        int at = args.indexOf("--source");
        List<String> words = args.stream().filter(a -> !"--timing".equals(a)).toList();
        if (at < 0 || at + 1 >= args.size() || words.size() != 3) {
            return usage(err);
        }
        long start = System.nanoTime();
        Session.Answer answer =
                new Session().ask(Paths.get(args.get(at + 1)).toAbsolutePath(), words.get(2));
        out.println(answer.text());
        if (timing) {
            err.println("answer " + (System.nanoTime() - start) / 1_000_000 + " ms");
        }
        return answer.failed() ? 1 : 0;
    }
}
