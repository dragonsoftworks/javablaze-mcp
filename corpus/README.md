# Corpus scorer

`mvn verify -Pcorpus` scores the source index on the apps pinned in `apps.json` (cloned into
`~/.cache/javablaze/apps`, newest 8 kept; `-Dcorpus.source=DIR` uses checkouts there instead). Without checkouts the
tests skip. The plain `mvn verify` never runs them. The default run scores 4 apps (petclinic-ms, realworld, kafka-ui,
halo); `-Dcorpus.apps=a,b` picks others from `apps.json`. `LIMITS.md` lists the rows the truth itself cannot score
(it lacks them or models them differently), so no rule of the index can reach them.

- Callers are scored per using method: a call line counts as its enclosing method (the index's own declarations, both sides), so repeated uses in one method are one hit.
- Key of a row: `file:line` of the call site (callers, calls) or of the route or listener. Routes and listeners may be
  one line off (annotation line against method line).
- `truth/<app>.json`: engine rows kept as files: routes, listeners, test files, and up to 200 sampled callers and
  calls queries (`Type.method`, one in 16 by hash). The engine is needed only to re-export them:
  `mvn test -Pcorpus -Dtest=CorpusTest#engineExportsTheTruth -Dcorpus.engine=JAR -Dcorpus.source=DIR`.
- Engine rows used (written against engine commit 032b3bf2): calls `origin, kind, file, line, method, targets[].id`
  (origin `unresolved`/`error`, kind `new`, test files and constructors are left out); members `owner`;
  files `path, test`; graph nodes `kind, sub, name, cites, confidence` (http entries and jobs; `unknown` skipped);
  edges `consumes` from event topics (`sites[].cites`).
- A group whose truth has no rows has no precision or recall: it prints `n/a  (truth has no rows; N rows reported)`, is stored with a null total, and is left out of the app total and the gate.
- Total is F1 of the pooled rows. The check fails when an app's total is under 95%, warm ask time is over 2x or build
  time over 1.5x `baseline.json` (growth under 50 ms is noise). `-Dcorpus.update=true` rewrites the baseline.
  An app whose misses are a recorded limit holds its own lower minimum in `floors.json` (with the reason), and still fails below it.
- Known oracle limit: calls inside lambda bodies sit under a lambda id in the engine, so the index's rows for them
  count as extra.

The `calls` truth sections come from the facts4j engine jar 0.2.1 (code index 1), the newer engine than the one that made the other sections.

Apps are scored as built. `generated` in `apps.json` names what only the app's build makes; a checkout without it prints
`not built, skipped`. kafka-ui declares its routes on generated API interfaces: build it by the recipe below, in its
checkout in the cache or in a `-Dcorpus.source=DIR`.

Built-checkout recipe for kafka-ui (one line per generated thing; nothing is committed into the checkout):
- Java API interfaces: `contract/build/generated` (gradle build of `contract`).
- OpenAPI spec: `contract-typespec/build/tsp/api/openapi.yaml` (`pnpm install && pnpm build` in `contract-typespec/api`).
- TypeScript client: in a temp dir `npm i @openapitools/openapi-generator-cli@2.31.0`, then in `frontend` run its `openapi-generator-cli generate` (reads `openapitools.json`, needs Java) into the ignored `frontend/src/generated-sources` (1.1M); delete the temp dir (66M).

thingsboard: truth from engine 0.2.1; no generated sources needed. Its total is under 95% (callers precision, listeners recall), so the check fails until those are fixed.

Local apps: `-Dcorpus.local=DIR` also scores the apps of `DIR/apps.json` (same shape; each app's `source` is a local
folder, no pin), with truth in `DIR/truth/<app>.json` and the baseline in `DIR/baseline.json` (`-Dcorpus.update=true`
writes there). DIR lives outside the repo; without the property nothing changes. Same gate, groups and output.
Export the truth: `-Dtest=CorpusTest#engineExportsTheTruth -Dcorpus.engine=JAR -Dcorpus.local=DIR`.

Group `request`: web call site joined to its route, row `file:line VERB /path`, exact match, from the `requests` key of `truth/<app>.json`. The truth is built by `corpus/tools/requests.mjs` (needs a `typescript` package dir; Node only to build truth): `node corpus/tools/requests.mjs <ts-dir> <openapi.yaml> <web-src-dir> <app-root>`, then paste the sorted array under `requests` (a re-export keeps it). `-Dcorpus.misses=all` prints every miss, not 5.

Other request truths (same row format, same `requests` key, Node only to build):
- halo (typescript-axios client): `node corpus/tools/requests-axios.mjs <ts-dir> ui/packages/api-client api-docs/openapi/v3_0/aggregated.json <app-root> ui/src ui/console-src ui/uc-src ui/packages`. Operation -> verb and path from the generated client, cross-checked with the checked-in spec; call sites `coreApiClient.a.b.op()` from the AST (also in `.vue` scripts).
- thingsboard (Angular HttpClient): `node corpus/tools/requests-angular.mjs <ts-dir> ui-ngx/src/app <app-root> <app-root>`. Every `this.http.get|post|put|delete|patch` site (all of them, not a sample: a sample would score every other index row as extra); the path is evaluated from the literal, template, local `url` or a string constant (`export const X = '/api/..'`), then joined to a route found by a text scan of the Spring controllers (class and method paths may be literals or Java string constants; most literal route wins; a tie between different paths or no route drops the site).

- a React app with hand-written `fetch`/`apiFetch` wrappers and `useApiQuery`/`useApiMutation` hooks (a local app): `node corpus/tools/requests-react.mjs <ts-dir> <web-src-dir> <java-dir> <app-root>`; `WRAPPERS=` and `HOOKS=name:VERB` env lists name other wrappers. Same route matcher as the Angular tool (`corpus/tools/spring-routes.mjs`, shared).

Group `request-type`: joined call site that literally names a TS type, row `file:line VERB /path  Type`, exact match, from the `requestTypes` key of `truth/<app>.json` (n/a with no rows). Built by `corpus/tools/request-types.mjs` from the `requests` rows: `node corpus/tools/request-types.mjs <ts-dir> truth/<app>.json <app-root>`. kafka-ui has no such call (its client is generated), so the group is n/a there; it is proven on fixtures in `ScoreTest`.
