package com.dragonsoftworks.javablaze.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.verbs.Tool;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;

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
    void warmingAMissingRootIsQuiet() throws Exception {
        session().warm(dir.resolve("gone"));
    }
}
