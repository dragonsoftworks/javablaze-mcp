package com.dragonsoftworks.javablaze.server;

import com.dragonsoftworks.javablaze.verbs.Tool;

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.json.schema.JsonSchemaValidator;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.ServerCapabilities;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** The MCP server: transport only. Each tool is one call on the {@link Session}. */
public final class McpStdio {

    /** How long a no-root server waits for the client's roots before the working directory. */
    private static final long FALLBACK_WAIT_MS = 5000;

    private static final String ROOT_PROPERTY =
            ",\"root\":{\"type\":\"string\",\"description\":\"Absolute path of the repository to"
                + " query. Always pass it when the repository is not the one the server was started"
                + " in (another project, a git worktree); without it the server's own repository is"
                + " read.\"}";

    /** The SDK's own validator needs a library the jar does not carry; the handler checks. */
    private static final JsonSchemaValidator INPUT_IS_CHECKED_BY_THE_HANDLER =
            (schema, input) -> JsonSchemaValidator.ValidationResponse.asValid(null);

    private McpStdio() {}

    /**
     * Serves {@code in} to {@code out} until {@code in} ends, then the process exits: the transport
     * threads are daemons and ignore a closed stdin.
     */
    public static void serve(Session session, Path root, InputStream in, OutputStream out) {
        Prewarm prewarm = new Prewarm(session);
        AtomicBoolean listed = new AtomicBoolean(root != null);
        if (root != null) {
            prewarm.explicit(root);
        }
        McpServer.sync(
                        new StdioServerTransportProvider(
                                McpJsonDefaults.getMapper(), endsProcess(in), out))
                .jsonSchemaValidator(INPUT_IS_CHECKED_BY_THE_HANDLER)
                .validateToolInputs(false)
                .serverInfo("javablaze", Version.NUMBER)
                .capabilities(ServerCapabilities.builder().tools(false).build())
                .instructions(Tool.INSTRUCTIONS)
                .rootsChangeHandler((exchange, roots) -> prewarm.roots(roots))
                .tools(
                        tools(
                                session,
                                () ->
                                        Objects.requireNonNullElseGet(
                                                prewarm.defaultRoot(), McpStdio::cwd),
                                exchange -> {
                                    if (listed.compareAndSet(false, true)) {
                                        listRoots(exchange, prewarm);
                                    }
                                }))
                .build();
        if (root == null) {
            Thread late = new Thread(() -> lateFallback(prewarm, listed), "javablaze-roots");
            late.setDaemon(true);
            late.start();
        }
        try {
            Thread.currentThread().join();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Path cwd() {
        return Paths.get("").toAbsolutePath();
    }

    private static void lateFallback(Prewarm prewarm, AtomicBoolean listed) {
        try {
            Thread.sleep(FALLBACK_WAIT_MS);
            if (listed.compareAndSet(false, true)) {
                prewarm.fallback(cwd());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Reads the client's roots; a client without roots support gets the working directory. */
    private static void listRoots(McpSyncServerExchange exchange, Prewarm prewarm) {
        McpSchema.ClientCapabilities caps = exchange.getClientCapabilities();
        if (caps != null && caps.roots() != null) {
            prewarm.roots(exchange.listRoots().roots());
        }
        prewarm.fallback(cwd());
    }

    private static List<SyncToolSpecification> tools(
            Session session, Supplier<Path> root, Consumer<McpSyncServerExchange> onCall) {
        return Arrays.stream(Tool.values()).map(tool -> spec(tool, session, root, onCall)).toList();
    }

    private static String schema(Tool tool) {
        String arg = tool.argument();
        String depth =
                tool.takesDepth() ? "," + property("depth", "integer", tool.depthHelp()) : "";
        String page = tool.takesPage() ? "," + property("page", "integer", Tool.PAGE_HELP) : "";
        String required = tool.required() ? ",\"required\":[\"" + arg + "\"]" : "";
        return "{\"type\":\"object\",\"properties\":{"
                + property(arg, "string", tool.argumentHelp())
                + depth
                + page
                + ROOT_PROPERTY
                + "}"
                + required
                + ",\"additionalProperties\":false}";
    }

    /** One schema property; the help text never holds a double quote or a backslash. */
    private static String property(String name, String type, String help) {
        return "\"" + name + "\":{\"type\":\"" + type + "\",\"description\":\"" + help + "\"}";
    }

    private static SyncToolSpecification spec(
            Tool tool,
            Session session,
            Supplier<Path> root,
            Consumer<McpSyncServerExchange> onCall) {
        return SyncToolSpecification.builder()
                .tool(
                        McpSchema.Tool.builder()
                                .name(tool.word())
                                .inputSchema(McpJsonDefaults.getMapper(), schema(tool))
                                .description(tool.description())
                                .build())
                .callHandler((exchange, request) -> {
                    onCall.accept(exchange);
                    return reply(tool, session, root.get(), request.arguments());
                })
                .build();
    }

    private static CallToolResult reply(
            Tool tool, Session session, Path fallback, Map<String, Object> args) {
        Map<String, Object> given = Objects.requireNonNullElseGet(args, Map::of);
        String value = text(given.get(tool.argument()));
        if (tool.required() && value.isBlank()) {
            return result("Give " + tool.argument() + ".", true);
        }
        int depth = number(given.get("depth"), 0);
        int page = number(given.get("page"), 1);
        Session.Answer answer = session.call(repoRoot(fallback, given), tool, value, depth, page);
        return result(answer.text(), answer.failed());
    }

    private static int number(Object o, int none) {
        return Optional.ofNullable(o).map(Object::toString).map(Integer::parseInt).orElse(none);
    }

    private static String text(Object o) {
        return Optional.ofNullable(o).map(Object::toString).orElse("");
    }

    private static Path repoRoot(Path fallback, Map<String, Object> given) {
        String raw = text(given.get("root"));
        return raw.isBlank() ? fallback : Paths.get(raw).toAbsolutePath().normalize();
    }

    private static CallToolResult result(String s, boolean error) {
        return CallToolResult.builder().addTextContent(s).isError(error).build();
    }

    private static InputStream endsProcess(InputStream in) {
        return new EndingStream(in);
    }

    /** Standard input that ends the process when the client closes it. */
    private static final class EndingStream extends FilterInputStream {
        EndingStream(InputStream in) {
            super(in);
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n < 0) {
                System.exit(0);
            }
            return n;
        }
    }
}
