# Corpus scorer

`mvn verify -Pcorpus` scores the source index on the apps pinned in `apps.json` (cloned into
`~/.cache/javablaze/apps`, newest 8 kept; `-Dcorpus.source=DIR` uses checkouts there instead). Without checkouts the
tests skip. The plain `mvn verify` never runs them.

- Key of a row: `file:line` of the call site (callers, calls) or of the route or listener. Routes and listeners may be
  one line off (annotation line against method line).
- `truth/<app>.json`: engine rows kept as files: routes, listeners, test files, and up to 200 sampled callers and
  calls queries (`Type.method`, one in 16 by hash). The engine is needed only to re-export them:
  `mvn test -Pcorpus -Dtest=CorpusTest#engineExportsTheTruth -Dcorpus.engine=JAR -Dcorpus.source=DIR`.
- Engine rows used (written against engine commit 032b3bf2): calls `origin, kind, file, line, method, targets[].id`
  (origin `unresolved`/`error`, kind `new`, test files and constructors are left out); members `owner`;
  files `path, test`; graph nodes `kind, sub, name, cites, confidence` (http entries and jobs; `unknown` skipped);
  edges `consumes` from event topics (`sites[].cites`).
- Total is F1 of the pooled rows. The check fails when an app's total is under 95%, warm ask time is over 2x or build
  time over 1.5x `baseline.json` (growth under 50 ms is noise). `-Dcorpus.update=true` rewrites the baseline.
- Known oracle limit: calls inside lambda bodies sit under a lambda id in the engine, so the index's rows for them
  count as extra.

The `calls` truth sections come from the facts4j engine jar 0.2.1 (code index 1), the newer engine than the one that made the other sections.

kafka-ui: its routes are declared on generated API interfaces (`contract/build/generated`), which exist only in a built
checkout. Score it with `-Dcorpus.source=DIR` on a built checkout; the pinned clone has no generated sources (3 of 99 routes).

thingsboard: truth from engine 0.2.1; no generated sources needed. Its total is under 95% (callers precision, listeners recall), so the check fails until those are fixed.
