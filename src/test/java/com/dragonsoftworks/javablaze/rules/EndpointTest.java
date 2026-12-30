package com.dragonsoftworks.javablaze.rules;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.index.SourceIndex;
import com.dragonsoftworks.javablaze.model.FFile;
import com.dragonsoftworks.javablaze.model.Rule;

import org.eclipse.jdt.internal.compiler.CompilationResult;
import org.eclipse.jdt.internal.compiler.ast.AbstractMethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.Annotation;
import org.eclipse.jdt.internal.compiler.ast.MarkerAnnotation;
import org.eclipse.jdt.internal.compiler.ast.MethodDeclaration;
import org.eclipse.jdt.internal.compiler.ast.SingleTypeReference;
import org.eclipse.jdt.internal.compiler.ast.TypeDeclaration;
import org.eclipse.jdt.internal.compiler.batch.CompilationUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;

class EndpointTest {

    /** A guard list that throws when the first method reads it, as a broken rule would. */
    private static final class Throwing extends AbstractList<String> {
        private int reads;

        @Override
        public boolean isEmpty() {
            reads++;
            if (reads == 1) {
                throw new IllegalStateException("broken rule");
            }
            return true;
        }

        @Override
        public String get(int i) {
            throw new IndexOutOfBoundsException();
        }

        @Override
        public int size() {
            return 0;
        }
    }

    private static Annotation marker(String name) {
        return new MarkerAnnotation(new SingleTypeReference(name.toCharArray(), 0), 0);
    }

    private static MethodDeclaration method(CompilationResult cr, String name) {
        MethodDeclaration md = new MethodDeclaration(cr);
        md.selector = name.toCharArray();
        md.annotations = new Annotation[] {marker("GET")};
        return md;
    }

    @Test
    void aThrowingRuleSurfacesAsABug() {
        Rule rule = Rule.endpoint(List.of("jakarta.ws.rs.GET"), "GET", null, null, new Throwing());
        Endpoint endpoint = new Endpoint(List.of(rule), r -> false);
        CompilationResult cr =
                new CompilationResult(
                        new CompilationUnit("".toCharArray(), "A.java", "UTF-8"), 0, 1, 100);
        TypeDeclaration td = new TypeDeclaration(cr);
        td.annotations = new Annotation[] {marker("Marked")};
        td.methods = new AbstractMethodDeclaration[] {method(cr, "broken"), method(cr, "fine")};
        FFile file = new FFile("A.java");
        file.single.put("GET", "jakarta.ws.rs.GET");
        Endpoint.Source source =
                new Endpoint.Source(file, new HashMap<>(), new char[0], "A.java", p -> 1);
        assertThrows(
                IllegalStateException.class,
                () ->
                        endpoint.routes(
                                td,
                                "A",
                                List.of(""),
                                source,
                                new LinkedHashSet<>(),
                                new ArrayList<>()));
    }

    @Test
    void aFailedReadNamesItsFile(@TempDir Path root) throws IOException {
        Files.writeString(
                root.resolve("R.java"),
                "import jakarta.ws.rs.GET;\n"
                        + "@Deprecated\n"
                        + "class R { @GET public String a() { return null; } }");
        Rule rule = Rule.endpoint(List.of("jakarta.ws.rs.GET"), "GET", null, null, new Throwing());
        Endpoint endpoint = new Endpoint(List.of(rule), r -> false);

        IllegalStateException e =
                assertThrows(
                        IllegalStateException.class, () -> SourceIndex.build(root, 1, endpoint));

        assertTrue(e.getMessage().contains("R.java"), e.getMessage());
    }
}
