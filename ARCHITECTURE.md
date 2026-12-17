# javablaze-mcp architecture

javablaze-mcp answers by-name questions about a Java checkout (and the web code that calls it) over MCP. It parses
source only: no build, no classpath, nothing written to disk. The index lives in memory, one per process. Where it
cannot answer, it says nothing.

## Layers and dependency direction

`model` <- `rules` <- `index` <- `verbs` <- `server`. A layer imports only the ones to its left. Only
`index/web/Syntax` imports `org.treesitter`; only the index and rules import ECJ.

- `model`: plain data. `FFile`, `FType`, `FMethod`, `Site` (one call site), `TypeUse`, `Route`, `Bind` (field bound to
  a config key), `Ctx`, `TExpr` (a type expression kept unresolved), `Rule`, and the `Corpus` interface a rule reads.
  `model/web`: `Request`, `UiRoute`, `WebNode`.
- `rules`: framework knowledge as tables, and the interpreters that read them. No index state.
- `index`: parses files, holds the by-name maps, resolves receivers, checks freshness. `index/web` reads web files.
- `verbs`: the four tools. They read the index and write text.
- `server`: `Main` (command line), `McpStdio` (MCP over stdin and stdout), `Session` (the held index), `Prewarm`.

## The index

`SourceIndex.build(root, threads)` lists the files (`Sources`), parses each Java file on a thread pool and assembles
the maps. The Java parse is ECJ (`org.eclipse.jdt:ecj`), syntax only: no bindings.

`Sources` is the one owner of what is read: Java files, configuration files (`ConfigFiles`) and web files, relative
with `/`, sorted. Hidden folders, dependency folders, other checkouts and what git ignores are skipped; the generated
sources of an ignored build folder are kept.

Stored per file, by simple name:
- types (`FType`: fqn, supertypes, field types, annotations, bean and wire names, line range);
- methods (`FMethod`: parameters, return, static, annotations and their lines);
- call sites (`Site`): name, argument count, written receiver, arguments, enclosing context; test files keep call
  sites only;
- type uses, routes, config-bound fields (`Bind`), imports (single, on demand, static).

A receiver stays a written type expression (`TExpr`). `ReceiverTyping` resolves a site to at most one target by the
receiver's written type: locals in scope, fields, parameters, imports, supertypes. The result is memoised per site
(and per type for supertypes). A site with no single target stays unresolved and is not guessed.

Web files (`.ts`, `.tsx`, `.html`, under a folder with `package.json` and no Java build file) are listed at build and
parsed on the first question that needs them. `Syntax` runs tree-sitter queries; only captures become `WebNode`s and
the native tree is closed before return. `Requests`, `Routes`, `Wrappers`, `Resolve` and `FileInfo` turn the nodes
into `Request` and `UiRoute` rows. `Resolve` follows imports by path and name (tsconfig `paths`, `baseUrl`, barrels
to depth 8), with no types. A platform with no tree-sitter native turns the frontend off; Java answers do not change.

Config keys (`ConfigKeys`) are read from the files on the first question that names a key.

### Freshness

`Session` holds one `SourceIndex`. On each ask, `Freshness.changed()` stats every held file: a size or mtime
difference is confirmed by content hash (a touch with the same content is no change). Each folder above a held file
is compared by mtime; only a moved folder relists the tree. Any change, or another root, rebuilds the index.

## Rules as tables

One file per framework in `rules/`: `SpringWeb`, `Jaxrs`. Each is a `List<Rule>`:

```java
record Rule(String means, List<String> fqns, Set<On> on, String httpMethod,
            String httpMethodArg, List<String> pathArgs,
            List<String> unlessOwnerHas, boolean inherited)
```

A rule says what an annotation means (`means`: `endpoint`, `endpoint-base`, `endpoint-path`) and where it may stand
(`On`). Builders: `Rule.endpoint`, `Rule.base`, `Rule.subPath`. `Rules.TABLES` lists the tables and fails at class load
when one FQN is in two of them.

One interpreter per meaning: `Endpoint` reads the three endpoint meanings, matching an annotation by written name,
imports and package. Other interpreters read code shapes that are not one annotation: `spring/SpringRules` (routes and
`@Value` bindings), `SpringFunctional` (`route()` chains), `SpringMounts` (mount prefixes), `SpringListeners`,
`Lombok` (generated members), `support/GeneratedSources`. Web: `web/HttpRules` (client calls),
`web/ReactRouter`, `web/AngularRouter` (route tables), `web/Fold` (folds a string expression, or gives null).

Add a framework:
1. Add `rules/<Framework>.java` with a `TABLE` of `Rule`s. Fully qualified names only.
2. Add the table to `Rules.TABLES`.
3. Add a fixture under `src/test/resources/fixtures` and a golden under `src/test/resources/golden`.

A new meaning needs one new interpreter, not a branch in the index.

## The tools

Call grammar (`Grammar`): `<tool> <target> [depth N] [page N]`. `Tool` holds each word, argument and description.

| tool | argument | answers |
|---|---|---|
| `search` | pattern (`*`, `?`, case-blind) | types, members, routes, config keys by name |
| `used_by` | method, type, route or key; `depth` 1 to 5 | who uses it, level by level, up to routes and listeners |
| `calls` | method or route; `depth` 1 to 3 | what it calls; an interface method lists its implementations |
| `entry_points` | optional word or group | routes, listeners, scheduled methods, ui routes |

A row is `  file:line  subject  [tags]`, two-space indented, a section header `name (count)` above its rows, 100 rows a
page with a `+N more (offset M)` footer (`Reply`). `Lookup` owns how a hit reads.

Tags print only when they change how far a row is trusted: `depth N` (not the first level), `test`,
`outside sources`, `library supertype`, `ambiguous` (several candidates), `overload <signature>`. A typed match prints none.

## The web join

`index/web/Join` joins `Request`s to Java `Route`s:
- A request is a verb and a path folded from the code. A part that does not fold is a wildcard (`{}`); a request whose
  verb or path cannot be read gives no row.
- A route matches when the verb and segment count agree and no literal segment faces a different literal.
- The route with the most agreeing literal segments wins. A tie gives no edge.
- A literal that only an unknown part of the request stands against is no evidence; a trailing query is dropped.

Edges sort by request, then route. `used_by` of a route lists the requests that reach it; `calls` of a request path
starts at the handler.

## The output rule

Say only what is known; silence otherwise. No `unknown` words, no failure counts, no empty sections. A repo with no
frontend prints what it prints without one. A tie or an unreadable part gives no row or edge. A file that fails to parse
is left out; a throw in a query becomes one `Check failed` reply.

Code is read as syntax, not as text. Regex is allowed where it is the simplest correct reader of a small string (a
name, a literal escape, a `@Value` string), never for code structure. Each use carries a `// regex:` comment that
says why.

## Determinism

Rows sort by file, then line (`Lookup`); edges and sections sort by fixed keys; the file list is sorted. Paths are
relative to the root, so the same checkout gives the same bytes from any folder. Goldens in `src/test/resources/golden`
fix the text of every verb on the fixtures.

## The scorer

`corpus/README.md` is the reference.
- `corpus/apps.json` pins public apps by commit; `mvn verify -Pcorpus` clones and scores them.
- `corpus/truth/<app>.json` holds expected routes, listeners, test files and sampled callers and calls.
- Score is F1 of pooled rows; an app below 95 fails the gate.
- `corpus/baseline.json` holds warm ask time and build time; more than 2x or 1.5x fails.
- Plain `mvn verify` never runs the corpus.

## Limits

- No types beyond what is written. A receiver is typed from locals, fields, parameters, imports and supertypes;
  there is no inference.
- A lambda parameter has no written type, so a call on it is not resolved. Chained generics (`a.get().stream()`)
  lose the type at the first generic return.
- Types outside the sources (libraries) are known by simple name only: a call into them is tagged
  `outside sources`, or `library supertype` when inherited.
- Overloads are told apart by argument count and by argument types known by name; one fitting overload is tagged
  `overload <signature>`, anything else gets no overload tag.
- A path or constant that is not a literal or a same-file or imported constant gives no route.
- Generated sources are read when their folder is kept by git ignore rules and exists; a route on a generated
  interface is cited at the overriding method.
- Web: only fetch, axios and Angular client calls, React Router and Angular route tables; no dynamic URLs.
- One index per process, one root at a time.
