package com.dragonsoftworks.javablaze.server;

import com.dragonsoftworks.javablaze.index.Snapshot;
import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.verbs.Grammar;
import com.dragonsoftworks.javablaze.verbs.Tool;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

/** One held index per process, replaced when the root changes or a source file does. */
public final class Session {

    private static final long MIN_HEAP_BYTES = 512L << 20;
    private static final int THREADS = 8;

    /** A reply text; failed when it is an error and not an answer. */
    public record Answer(String text, boolean failed) {}

    private SourceIndex held;
    private Grammar grammar;
    private Path heldRoot;

    /**
     * The reply to a question written as a call; every throw becomes one reply. One ask runs at a
     * time: the index memoises what it resolves and is replaced when the tree changes.
     */
    @SuppressWarnings("PMD.AvoidCatchingGenericException") // every throw becomes one reply
    public synchronized Answer ask(Path root, String question) {
        if (Runtime.getRuntime().maxMemory() < MIN_HEAP_BYTES) {
            return new Answer("javablaze: needs at least 512 MB of heap", true);
        }
        try {
            Grammar grammar = grammarFor(root);
            return grammar.brief(question)
                    .map(b -> new Answer(b.text(), b.failed()))
                    .or(() -> grammar.unused(question).map(b -> new Answer(b.text(), b.failed())))
                    .orElseGet(() -> new Answer(grammar.answer(question), false));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Answer("Check failed: interrupted", true);
        } catch (Throwable t) {
            return failure(t);
        }
    }

    public Answer call(Path root, Tool tool, String target, int depth, int page) {
        return ask(root, new Grammar.Call(tool, target, depth, page).text());
    }

    /** Builds the root's index ahead of the first question. */
    public void warm(Path root) {
        call(root, Tool.ENTRY_POINTS, "", 0, 1);
    }

    private Grammar grammarFor(Path root) throws IOException, InterruptedException {
        Path real = root.toRealPath();
        if (grammar == null || !real.equals(heldRoot) || held.changed()) {
            Snapshot earlier = held != null && real.equals(heldRoot) ? held.snapshot() : null;
            // the old index goes first: a large one would not fit beside the new one
            grammar = null;
            held = null;
            held =
                    earlier == null
                            ? SourceIndex.build(real, THREADS)
                            : SourceIndex.update(real, THREADS, earlier);
            heldRoot = real;
            grammar = new Grammar(held);
        }
        return grammar;
    }

    private Answer failure(Throwable cause) {
        boolean full =
                Stream.iterate(cause, Objects::nonNull, Throwable::getCause)
                        .anyMatch(OutOfMemoryError.class::isInstance);
        if (full) {
            grammar = null;
            held = null;
        }
        return new Answer(
                "Check failed: " + cause.getClass().getSimpleName() + ": " + cause.getMessage(),
                true);
    }
}
