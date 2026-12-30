package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/** The server as a client sees it: lines in, lines out, one process. */
@Timeout(60)
class McpStdioTest {

    private static final String INITIALIZE =
            "{\"jsonrpc\":\"2.0\",\"id\":0,\"method\":\"initialize\",\"params\":{"
                    + "\"protocolVersion\":\"2025-06-18\",\"capabilities\":{},"
                    + "\"clientInfo\":{\"name\":\"t\",\"version\":\"1\"}}}";

    @TempDir Path dir;

    private final class Server implements AutoCloseable {
        private final Process process;
        private final BufferedWriter in;
        private final BufferedReader out;

        Server() throws Exception {
            Files.writeString(dir.resolve("Gram.java"), "class Gram { void f() {} }");
            process =
                    new ProcessBuilder(
                                    Path.of(System.getProperty("java.home"), "bin", "java")
                                            .toString(),
                                    "-cp",
                                    System.getProperty("java.class.path"),
                                    Main.class.getName(),
                                    "mcp",
                                    dir.toString())
                            .redirectError(ProcessBuilder.Redirect.DISCARD)
                            .start();
            in =
                    new BufferedWriter(
                            new OutputStreamWriter(
                                    process.getOutputStream(), StandardCharsets.UTF_8));
            out =
                    new BufferedReader(
                            new InputStreamReader(
                                    process.getInputStream(), StandardCharsets.UTF_8));
            send(INITIALIZE);
            reply();
            send("{\"jsonrpc\":\"2.0\",\"method\":\"notifications/initialized\"}");
        }

        void send(String line) throws IOException {
            in.write(line);
            in.write('\n');
            in.flush();
        }

        /** The next line; a server that says nothing fails the test instead of hanging it. */
        String reply() throws Exception {
            return CompletableFuture.supplyAsync(this::line).get(20, TimeUnit.SECONDS);
        }

        private String line() {
            try {
                return out.readLine();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        boolean endsAfterInput() throws IOException, InterruptedException {
            in.close();
            return process.waitFor(20, TimeUnit.SECONDS);
        }

        @Override
        public void close() {
            process.destroyForcibly();
        }
    }

    private static String call(String tool, String arguments) {
        return "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\""
                + tool
                + "\",\"arguments\":"
                + arguments
                + "}}";
    }

    @Test
    void aLineThatIsNoMessageIsAnErrorAndTheServerGoesOn() throws Exception {
        try (Server server = new Server()) {
            server.send("{not json");
            String error = server.reply();
            assertTrue(error.contains("\"id\":null"), error);
            assertTrue(error.contains("-32700"), error);
            server.send("");
            server.send("{\"jsonrpc\":\"2.0\"}");
            String invalid = server.reply();
            assertTrue(invalid.contains("-32600"), invalid);
            server.send(call("search", "{\"pattern\":\"Gram\"}"));
            String answer = server.reply();
            assertTrue(answer.contains("Gram.java:1  Gram"), answer);
            assertTrue(server.endsAfterInput());
            assertEquals(0, server.process.exitValue());
        }
    }

    @Test
    void anArgumentTheToolDoesNotTakeAsGivenIsNamed() throws Exception {
        String[][] bad = {
            {"used_by", "{\"target\":\"Gram\",\"page\":\"abc\"}", "`page` must be a whole number"},
            {"used_by", "{\"target\":\"Gram\",\"depth\":1.5}", "`depth` must be a whole number"},
            {"source", "{\"target\":\"Gram\",\"page\":2}", "`page` is unknown"},
            {"search", "{\"pattern\":[\"Gram*\"]}", "`pattern` must be a string"},
            {"search", "{\"pattern\":\"Gram\",\"pgae\":2}", "`pgae` is unknown"},
            {"search", "{\"pattern\":\"Gram\",\"root\":123}", "`root` must be a string"},
        };
        try (Server server = new Server()) {
            for (String[] c : bad) {
                server.send(call(c[0], c[1]));
                String reply = server.reply();
                String takes =
                        switch (c[0]) {
                            case "used_by" -> "`target`, `depth`, `page`, `root`";
                            case "source" -> "`target`, `root`";
                            default -> "`pattern`, `page`, `root`";
                        };
                assertTrue(reply.contains("\"isError\":true"), reply);
                assertTrue(
                        reply.contains("Argument " + c[2] + "; " + c[0] + " takes " + takes + "."),
                        reply);
            }
            server.send(call("search", "{\"pattern\":\"Gram\",\"page\":\"1\"}"));
            String answer = server.reply();
            assertTrue(answer.contains("Gram.java:1  Gram"), answer);
        }
    }
}
