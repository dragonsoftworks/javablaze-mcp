package com.dragonsoftworks.javablaze.index;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.dragonsoftworks.javablaze.model.FMember;
import com.dragonsoftworks.javablaze.model.FMethod;
import com.dragonsoftworks.javablaze.model.FType;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

/** Annotations and their lines are kept on every kind of declaration. */
class AnnotationIndexTest {

    @Test
    void annotationsAreKeptWithTheirLines(@TempDir Path root) throws Exception {
        Files.writeString(
                root.resolve("Sample.java"),
                """
                package p;
                @q.Marked
                class Sample {
                  @Marked int field;
                  @Marked Sample(@Marked int n) {}
                  @Marked void work(@Marked String s) {}
                  enum Kind {
                    @Marked ONE
                  }
                  record Pair(@Marked int left) {}
                }
                """);
        SourceIndex index = SourceIndex.build(root, 1);
        FType sample = index.types("Sample").get(0);
        assertEquals(2, sample.annotationLines.get("Marked"));
        assertEquals(2, sample.annotationLines.get("q.Marked"));
        FMember field = sample.member("field");
        assertEquals(4, field.annotationLines().get("Marked"));
        FMethod ctor =
                sample.methods.stream()
                        .filter(m -> "<init>".equals(m.name) && !m.implicit)
                        .findFirst()
                        .orElseThrow();
        assertEquals(5, ctor.annotationLines.get("Marked"));
        assertEquals(5, ctor.paramAnnotations.get(0).get("Marked"));
        FMethod work =
                sample.methods.stream()
                        .filter(m -> "work".equals(m.name))
                        .findFirst()
                        .orElseThrow();
        assertEquals(6, work.annotationLines.get("Marked"));
        assertEquals(6, work.paramAnnotations.get(0).get("Marked"));
        FType kind = index.types("Kind").get(0);
        assertEquals(8, kind.member("ONE").annotationLines().get("Marked"));
        FType pair = index.types("Pair").get(0);
        assertEquals(10, pair.member("left").annotationLines().get("Marked"));
    }
}
