package com.dragonsoftworks.javablaze.score;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

/**
 * Runs the engine once on an app and keeps its truth file; the engine's own output is deleted at
 * once.
 */
final class Export {

    private Export() {}

    static void run(Path engine, Path source, Path truthFile)
            throws IOException, InterruptedException {
        Path out = Files.createTempDirectory("javablaze-oracle-");
        try {
            // ParallelGC and a bounded heap: the engine is heavy and runs alone
            int code =
                    new ProcessBuilder(
                                    "java",
                                    "-XX:+UseParallelGC",
                                    "-XX:MaxRAMPercentage=60",
                                    "-jar",
                                    engine.toString(),
                                    "system",
                                    source.toString(),
                                    out.toString())
                            .redirectErrorStream(true)
                            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                            .start()
                            .waitFor();
            if (code != 0) {
                throw new IOException("engine failed on " + source);
            }
            // the request rows come from corpus/tools: keep them over a re-export
            Set<String> requests =
                    Files.exists(truthFile) ? Oracle.load(truthFile).requests() : Set.of();
            Set<String> types =
                    Files.exists(truthFile) ? Oracle.load(truthFile).requestTypes() : Set.of();
            Oracle.read(out).withRequests(requests, types).save(truthFile);
        } finally {
            Apps.delete(out);
        }
    }
}
