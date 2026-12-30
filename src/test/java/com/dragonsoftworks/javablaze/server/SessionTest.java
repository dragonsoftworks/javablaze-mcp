package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.verbs.Tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

class SessionTest {

    @TempDir Path dir;

    private Session session() throws Exception {
        Files.writeString(dir.resolve("A.java"), "class Alpha { void f() {} }");
        return new Session();
    }

    @Test
    void aQuestionIsAnswered() throws Exception {
        Session.Answer a = session().ask(dir, "search Alpha");
        assertFalse(a.failed());
        assertTrue(a.text().contains("Alpha"), a.text());
    }

    @Test
    void aCallByToolIsAnswered() throws Exception {
        Session.Answer a = session().call(dir, Tool.SEARCH, "Alpha", 0, 1);
        assertTrue(a.text().contains("Alpha"), a.text());
    }

    @Test
    void aPageBelowOneAndANegativeDepthAreTheDefault() throws Exception {
        Session s = session();
        assertEquals(
                s.call(dir, Tool.SEARCH, "Alpha", 0, 1).text(),
                s.call(dir, Tool.SEARCH, "Alpha", -1, 0).text());
    }

    @Test
    void aTargetOfACallIsNeverReadAsADepthOrAPage() throws Exception {
        Session s = session();
        for (String target : List.of("Alpha page 2", "Alpha depth 2")) {
            String text = s.call(dir, Tool.USED_BY, target, 0, 1).text();
            assertTrue(text.startsWith("Not found: " + target), text);
        }
    }

    @Test
    void aMissingRootIsAFailedCheckNeverAThrow() throws Exception {
        Session.Answer a = session().ask(dir.resolve("gone"), "search Alpha");
        assertTrue(a.failed());
        assertTrue(a.text().startsWith("Check failed: "), a.text());
    }

    @Test
    void aQuestionNoCallReadsIsOneLine() throws Exception {
        Session.Answer a = session().ask(dir, "nope");
        assertTrue(a.text().startsWith("Unknown question"), a.text());
    }

    @Test
    void aChangedFileIsReadOnTheNextAsk() throws Exception {
        Session s = session();
        assertFalse(s.ask(dir, "search Beta").text().contains("Beta ("));
        Files.writeString(dir.resolve("B.java"), "class Beta {}");
        Files.setLastModifiedTime(dir, FileTime.fromMillis(System.currentTimeMillis() + 5000));
        assertTrue(s.ask(dir, "search Beta").text().contains("Beta"));
    }

    @Test
    void aWarmedRootAnswersAndANewRootReplacesTheHeldIndex(@TempDir Path other) throws Exception {
        Session s = session();
        s.warm(dir);
        assertTrue(s.ask(dir, "search Alpha").text().contains("Alpha"));
        Files.writeString(other.resolve("B.java"), "class Beta {}");
        assertTrue(s.ask(other, "search Beta").text().contains("Beta"));
        assertTrue(s.ask(dir, "search Alpha").text().contains("Alpha"));
        assertFalse(s.ask(dir, "search Beta").text().contains("B.java"));
    }

    @Test
    void asksAtTheSameTimeAnswerLikeAsksOneAfterAnother() throws Exception {
        Files.writeString(
                dir.resolve("Target.java"),
                "class Target { Target self() { return this; } void hit() {} }");
        StringBuilder chain = new StringBuilder("var v0 = make();");
        for (int i = 1; i <= 40; i++) {
            chain.append("\n var v%d = v%d.self();\n v%d.hit();".formatted(i, i - 1, i));
        }
        for (int i = 0; i < 100; i++) {
            Files.writeString(
                    dir.resolve("User" + i + ".java"),
                    "class User%d { Target make() { return null; } void use() { %s } }"
                            .formatted(i, chain));
        }
        String question = "used_by Target.hit";
        String alone = new Session().ask(dir, question).text();
        for (int round = 0; round < 5; round++) {
            Session s = new Session();
            s.ask(dir, "search Target");
            CountDownLatch start = new CountDownLatch(1);
            try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
                Callable<String> ask =
                        () -> {
                            start.await();
                            return s.ask(dir, question).text();
                        };
                List<Future<String>> asks =
                        IntStream.range(0, 8).mapToObj(i -> pool.submit(ask)).toList();
                start.countDown();
                for (Future<String> a : asks) {
                    assertEquals(alone, a.get());
                }
            }
            assertEquals(alone, s.ask(dir, question).text());
        }
    }

    @Test
    void warmingAMissingRootIsQuiet() throws Exception {
        session().warm(dir.resolve("gone"));
    }
}
