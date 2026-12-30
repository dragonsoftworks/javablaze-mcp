package com.dragonsoftworks.javablaze.score;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Optional;

/**
 * {@code mvn verify -Pcorpus}: scores the pinned apps. {@code -Dcorpus.apps=a,b} picks apps, {@code
 * -Dcorpus.source=DIR} uses checkouts there, {@code -Dcorpus.update=true} rewrites the baseline,
 * {@code -Dcorpus.local=DIR} scores the local apps of DIR/apps.json (sources are folders; truth/
 * and baseline.json in DIR), {@code -Dcorpus.engine=JAR} re-exports the truth files from the engine
 * (needs the checkouts; the engine is never needed to score).
 */
@Tag("corpus")
class CorpusTest {

    private static final Path CORPUS = Paths.get("corpus");

    private static List<String> apps() {
        return List.of(
                System.getProperty("corpus.apps", "petclinic-ms,realworld,kafka-ui,halo")
                        .split(","));
    }

    private static Score.Config config() {
        String checkouts = System.getProperty("corpus.source");
        Path cache =
                Paths.get(
                        System.getProperty(
                                "corpus.cache",
                                System.getProperty("user.home") + "/.cache/javablaze/apps"));
        return new Score.Config(
                checkouts == null ? null : Paths.get(checkouts),
                new Apps(CORPUS.resolve("apps.json"), cache),
                CORPUS.resolve("truth"),
                CORPUS.resolve("baseline.json"),
                Boolean.getBoolean("corpus.update"));
    }

    @Test
    void sourceIndexScoresAgainstTheTruth() throws Exception {
        Score.Config cfg = config();
        assumeTrue(anyPresent(cfg), "no checkouts: nothing to score");
        assertTrue(
                Score.run(apps(), cfg, System.out), "a corpus check failed: see the lines above");
    }

    /** The apps of {@code -Dcorpus.local=DIR}: truth and baseline stay in DIR, outside the repo. */
    private static Optional<Score.Config> local() {
        String dir = System.getProperty("corpus.local", "");
        return dir.isBlank()
                ? Optional.empty()
                : Optional.of(
                        Score.Config.local(Paths.get(dir), Boolean.getBoolean("corpus.update")));
    }

    private static List<String> localApps(Score.Config cfg) throws Exception {
        return Apps.names(cfg.apps().pins()).stream()
                .filter(a -> System.getProperty("corpus.apps") == null || apps().contains(a))
                .toList();
    }

    @Test
    void localAppsScoreAgainstTheirOwnTruth() throws Exception {
        Optional<Score.Config> local = local();
        assumeTrue(local.isPresent(), "no -Dcorpus.local: nothing to score");
        Score.Config cfg = local.orElseThrow();
        assertTrue(
                Score.run(localApps(cfg), cfg, System.out),
                "a corpus check failed: see the lines above");
    }

    @Test
    void engineExportsTheTruth() throws Exception {
        String engine = System.getProperty("corpus.engine");
        assumeTrue(engine != null, "no -Dcorpus.engine: truth stays as checked in");
        Optional<Score.Config> localCfg = local();
        Score.Config cfg = localCfg.orElseGet(CorpusTest::config);
        for (String app : localCfg.isPresent() ? localApps(cfg) : apps()) {
            Path source = cfg.source(app).orElseThrow();
            Export.run(Paths.get(engine), source, cfg.truth().resolve(app + ".json"));
        }
    }

    private static boolean anyPresent(Score.Config cfg) throws Exception {
        for (String app : apps()) {
            if (cfg.source(app).isPresent() && Files.exists(cfg.truth().resolve(app + ".json"))) {
                return true;
            }
        }
        return false;
    }
}
