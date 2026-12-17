package com.dragonsoftworks.javablaze.server;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/** The command line: {@code ask --source <root> [--timing] <question>}, {@code mcp [<dir>]}. */
public final class Main {

    static final String USAGE =
            "usage: javablaze-mcp --version\n"
                    + "       javablaze-mcp --help\n"
                    + "       javablaze-mcp ask --source <root> [--timing] <question>\n"
                    + "       javablaze-mcp mcp [<dir>]\n";

    private Main() {}

    public static void main(String[] args) {
        List<String> rest = List.of(args);
        if (rest.size() == 1 && "--version".equals(rest.get(0))) {
            System.out.println("javablaze-mcp " + Version.NUMBER);
        } else if (rest.size() == 1 && "--help".equals(rest.get(0))) {
            System.out.print(USAGE);
        } else if (!rest.isEmpty() && "ask".equals(rest.get(0))) {
            ask(rest.subList(1, rest.size()));
        } else if (!rest.isEmpty() && rest.size() <= 2 && "mcp".equals(rest.get(0))) {
            Path dir = rest.size() == 2 ? Paths.get(rest.get(1)).toAbsolutePath() : null;
            McpStdio.serve(new Session(), dir, System.in, System.out);
        } else {
            usage();
        }
    }

    private static void usage() {
        System.err.print(USAGE);
        System.exit(2);
    }

    private static void ask(List<String> args) {
        boolean timing = args.contains("--timing");
        int at = args.indexOf("--source");
        List<String> words = args.stream().filter(a -> !"--timing".equals(a)).toList();
        if (at < 0 || at + 1 >= args.size() || words.size() != 3) {
            usage();
            return;
        }
        long start = System.nanoTime();
        Session.Answer answer =
                new Session().ask(Paths.get(args.get(at + 1)).toAbsolutePath(), words.get(2));
        System.out.println(answer.text());
        if (timing) {
            System.err.println("answer " + (System.nanoTime() - start) / 1_000_000 + " ms");
        }
        System.exit(answer.failed() ? 1 : 0);
    }
}
