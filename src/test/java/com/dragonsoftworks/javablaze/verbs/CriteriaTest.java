package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** A Criteria query keeps the entity type through EntityManager, Session and the builder chain. */
class CriteriaTest {

    private static final String SAMPLE =
            """
            package app;
            import jakarta.persistence.EntityManager;
            import jakarta.persistence.criteria.*;
            import java.util.List;
            class Note { private String title; public String getTitle() { return title; } }
            class NoteDao {
                private final EntityManager em; NoteDao(EntityManager em) { this.em = em; }
                List<String> criteria() {
                    CriteriaBuilder cb = em.getCriteriaBuilder();
                    CriteriaQuery<Note> query = cb.createQuery(Note.class);
                    Root<Note> note = query.from(Note.class);
                    query.select(note).where(cb.equal(note.get("title"), "x"));
                    return em.createQuery(query).getResultList().stream().map(n -> n.getTitle()).toList();
                }
                List<String> jpql() { return em.createQuery("select n from Note n", Note.class).getResultList().stream().map(n -> n.getTitle()).toList(); }
            }
            """;

    private static Grammar project(Path root, String source) throws Exception {
        Fixtures.write(root, "src/main/java/app/C.java", source);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void theSampleCriteriaQueryKeepsTheEntityType(@TempDir Path root) throws Exception {
        Grammar g = project(root, SAMPLE);
        String out = FlatRows.of(g.answer("used_by Note.getTitle"));
        assertTrue(out.contains("NoteDao.criteria"), out);
        assertTrue(out.contains("NoteDao.jpql"), out);
    }

    @Test
    void javaxCriteriaAndTheBuilderChainKeepTheType(@TempDir Path root) throws Exception {
        String source =
                """
                package app;
                import javax.persistence.EntityManager;
                import javax.persistence.criteria.*;
                import java.util.List;
                class Note { String title; String getTitle() { return title; } }
                class OldDao {
                    EntityManager em;
                    List<String> criteria() {
                        CriteriaQuery<Note> query = em.getCriteriaBuilder().createQuery(Note.class);
                        return em.createQuery(query).getResultList().stream().map(n -> n.getTitle()).toList();
                    }
                    List<String> chain() {
                        return em.createQuery(em.getCriteriaBuilder().createQuery(Note.class)).getResultList()
                            .stream().map(n -> n.getTitle()).toList();
                    }
                }
                """;
        Grammar g = project(root, source);
        String out = FlatRows.of(g.answer("used_by Note.getTitle"));
        assertTrue(out.contains("OldDao.criteria"), out);
        assertTrue(out.contains("OldDao.chain"), out);
    }

    @Test
    void sessionCriteriaKeepsTheTypeButCriteriaUpdateGivesNone(@TempDir Path root)
            throws Exception {
        String source =
                """
                package app;
                import jakarta.persistence.EntityManager;
                import jakarta.persistence.criteria.*;
                import java.util.List;
                import org.hibernate.Session;
                class Note { String title; String getTitle() { return title; } }
                class SessionDao {
                    EntityManager em; Session session;
                    List<String> criteria() {
                        CriteriaQuery<Note> query = em.getCriteriaBuilder().createQuery(Note.class);
                        return session.createQuery(query).getResultList().stream().map(n -> n.getTitle()).toList();
                    }
                    void update() {
                        CriteriaUpdate<Note> update = em.getCriteriaBuilder().createCriteriaUpdate(Note.class);
                        em.createQuery(update).getResultList().forEach(n -> n.getTitle());
                    }
                }
                """;
        Grammar g = project(root, source);
        String out = FlatRows.of(g.answer("used_by Note.getTitle"));
        assertTrue(out.contains("SessionDao.criteria"), out);
        assertFalse(out.contains("SessionDao.update"), out);
    }

    @Test
    void aQueryBuiltInsideTheCallKeepsTheType(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        """
                        package app;
                        import jakarta.persistence.EntityManager;
                        import jakarta.persistence.criteria.*;
                        class Note { String title; String getTitle() { return title; } }
                        class NoteDao {
                            EntityManager em;
                            String first(CriteriaBuilder cb, CriteriaQuery<Note> q, Root<Note> r) {
                                return em.createQuery(q.select(r).distinct(true).where(cb.isNull(r)).orderBy(cb.asc(r)))
                                    .getSingleResult().getTitle();
                            }
                        }
                        """);
        String out = FlatRows.of(g.answer("used_by Note.getTitle"));
        assertTrue(out.contains("NoteDao.first"), out);
    }
}
