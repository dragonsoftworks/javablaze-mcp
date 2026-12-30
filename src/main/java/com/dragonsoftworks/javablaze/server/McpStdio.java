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

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/** The MCP server: transport only. Each tool is one call on the {@link Session}. */
public final class McpStdio {

    /** How long a no-root server waits for the client's roots before the working directory. */
    private static final long FALLBACK_WAIT_MS = 5000;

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
                                McpJsonDefaults.getMapper(), new ClientInput(in, out), out))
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
        String properties =
                tool.arguments().stream()
                        .map(a -> property(a.name(), a.type(), a.help()))
                        .collect(Collectors.joining(","));
        String required =
                tool.arguments().stream()
                        .filter(Tool.Argument::required)
                        .map(a -> "\"" + a.name() + "\"")
                        .collect(Collectors.joining(","));
        return "{\"type\":\"object\",\"properties\":{"
                + properties
                + "}"
                + (required.isEmpty() ? "" : ",\"required\":[" + required + "]")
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
        String refused = refusal(tool, given).orElse("");
        if (!refused.isEmpty()) {
            return result(refused, true);
        }
        String value = text(given.get(tool.argument()));
        if (tool.required() && value.isBlank()) {
            return result("Give " + tool.argument() + ".", true);
        }
        int depth = number(given.get("depth"), 0);
        int page = number(given.get("page"), 1);
        Session.Answer answer = session.call(repoRoot(fallback, given), tool, value, depth, page);
        return result(answer.text(), answer.failed());
    }

    /** What is wrong with the first argument the tool cannot take as given. */
    private static Optional<String> refusal(Tool tool, Map<String, Object> given) {
        return given.entrySet().stream()
                .flatMap(e -> fault(tool, e.getKey(), e.getValue()).stream())
                .findFirst()
                .map(fault ->
                        "Argument "
                                + fault
                                + "; "
                                + tool.word()
                                + " takes "
                                + tool.arguments().stream()
                                        .map(a -> "`" + a.name() + "`")
                                        .collect(Collectors.joining(", "))
                                + ".");
    }

    private static Optional<String> fault(Tool tool, String name, Object value) {
        return tool.arguments().stream()
                .filter(a -> a.name().equals(name))
                .findFirst()
                .map(a -> wrongType(a.type(), value))
                .orElseGet(() -> Optional.of("is unknown"))
                .map(fault -> "`" + name + "` " + fault);
    }

    private static Optional<String> wrongType(String type, Object value) {
        boolean number = "integer".equals(type);
        if (value == null || (number ? whole(value).isPresent() : value instanceof String)) {
            return Optional.empty();
        }
        return Optional.of(number ? "must be a whole number" : "must be a string");
    }

    /** A whole number that fits an int, written as a number or as a string. */
    private static OptionalInt whole(Object o) {
        try {
            return OptionalInt.of(new BigDecimal(o.toString()).intValueExact());
        } catch (NumberFormatException | ArithmeticException e) {
            return OptionalInt.empty();
        }
    }

    private static int number(Object o, int none) {
        return o == null ? none : whole(o).orElse(none);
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

    /**
     * The client's lines, as the transport reads them. The transport stops reading for good at a
     * line it cannot read, so such a line is answered here and not passed on. The end of the input
     * ends the process.
     */
    private static final class ClientInput extends InputStream {
        private final BufferedInputStream in;
        private final OutputStream out;
        private byte[] line = new byte[0];
        private int at;

        ClientInput(InputStream in, OutputStream out) {
            this.in = new BufferedInputStream(in);
            this.out = out;
        }

        @Override
        public int read() throws IOException {
            fill();
            int c = line[at] & 0xff;
            at++;
            return c;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            fill();
            int n = Math.min(len, line.length - at);
            System.arraycopy(line, at, b, off, n);
            at += n;
            return n;
        }

        @Override
        public int available() {
            return line.length - at;
        }

        /** Holds the next message once the last one is read. */
        private void fill() throws IOException {
            while (at == line.length) {
                ByteArrayOutputStream next = new ByteArrayOutputStream();
                int c;
                do {
                    c = in.read();
                    if (c < 0) {
                        System.exit(0);
                    }
                    next.write(c);
                } while (c != '\n');
                if (isMessage(next.toString(StandardCharsets.UTF_8).strip())) {
                    line = next.toByteArray();
                    at = 0;
                }
            }
        }

        /** Whether the transport can read the line; a blank one is dropped without an answer. */
        private boolean isMessage(String text) throws IOException {
            if (text.isEmpty()) {
                return false;
            }
            try {
                McpSchema.deserializeJsonRpcMessage(McpJsonDefaults.getMapper(), text);
                return true;
            } catch (IOException e) {
                refuse(McpSchema.ErrorCodes.PARSE_ERROR, "Parse error");
            } catch (IllegalArgumentException e) {
                refuse(McpSchema.ErrorCodes.INVALID_REQUEST, "Invalid request");
            }
            return false;
        }

        private void refuse(int code, String message) throws IOException {
            String reply =
                    "{\"jsonrpc\":\"2.0\",\"id\":null,\"error\":{\"code\":"
                            + code
                            + ",\"message\":\""
                            + message
                            + "\"}}\n";
            // the transport writes each of its replies holding the same lock
            synchronized (out) {
                out.write(reply.getBytes(StandardCharsets.UTF_8));
                out.flush();
            }
        }
    }
}
