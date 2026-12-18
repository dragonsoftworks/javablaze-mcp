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
sources of an ignored build folder are kept, and the web walk keeps an ignored generated-code folder
(names in `rules/support/GeneratedFolders`).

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

## Members

- A field, enum constant or record component is an `FMember` (name, written type or null, line, type-argument names)
  on its `FType`; the first of a name wins. Annotation type members are indexed as methods. Members of an anonymous
  class are stored on the anonymous type and answered under the named type that encloses it.
- A use of a member name is stored as a `MemberUse` (name, written receiver or null, line, context), by identifier and
  unresolved. `Lookup.memberUses` resolves it at query time with `ReceiverTyping.memberOwners` and keeps the uses whose
  owner is the target's type.
- `used_by Type.NAME` (also `Type.field`) lists one row per using method: its first line, `xN` when it uses the member
  on N lines.
- `used_by Type.NAME` lists test reads of a field or constant as `test` rows: direct, static import, bare `case` label (typed by the
  selector) and through a Lombok accessor.
- `search`: a member row is a method, or a field, constant or component, matched by its name; `Type.NAME` is matched
  only when the pattern has a dot. A type matched by name is one declaration row with its member count; its members come with `search Type.*`. A route matches by path or handler; the verb only when the text has a space.
- A target that resolves but has no rows answers its row and `used_by (0)`, `calls (0)` or `entry_points (0)`; only an unresolved name is Not found. Field users include the call sites of the field's Lombok getter, setter and builder method.
- `Sub.NAME` where Sub declares no NAME resolves to the nearest supertype that does (`Lookup.findMethods`, `findMembers`); the row shows the declaring type.
- `calls Type.NAME` answers the member's own row (`Lookup.targetRow`) and nothing under it.
- `calls Type` lists what all the type's methods call, one folded row per called target (`xN`), like a method; a field
  or constant answers its own row. Not found names up to three close type names.
- A lambda parameter is typed from the declared type arguments of the receiver it is passed to (JDK collections,
  maps, streams, `Optional` in the small table `rules/JdkLambdas`), else from the functional interface a project
  method takes there.
  Recorded limit: no inference through generic chains (`list.stream().filter(x -> ...)`, `opt.get().m()`); such a
  parameter or receiver stays untyped and gives no row.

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
- A client method that sends `this.request({path, method})` sends only when called: its callers are the requests. A
  method of its class that calls it (`this.m()`) is the same wrapper, to depth 6; a cycle stops there. A call
  `x.m()` reaches the method when `x` is declared or imported as `const x = new Cls(...)`; any other receiver gives no
  edge. `path.replace("{p}", v)` keeps the written `{p}`.
- A generated axios operation (`localVarPath` and a `method` in an object-literal arrow) is a definition, not a
  request: the class method of the same name is the wrapper and its calls are the requests. A receiver that is a
  property chain `a.b.m()` on a name reaches the class when the name holds `new Cls()`, an object literal, or a call of a
  function with one top-level `return` of an object literal, and each property is a key whose value is an object or
  `new Cls()` (imports followed; anything else gives no edge). An import that lands in missing build output
  (`dist/...`) goes to the one source file that the package.json entries name without the output folder.

- A string constant (module or function scope, or imported) in a URL or template folds to its literal.
- `index/web/PathRefs`: a string literal in web code (an argument, an array element or a constant value) whose path
  equals a route path (`{x}` and `:x` as `{}`; no prefix, no query) is a reference with the verb unknown. `used_by` of
  the route lists it as `path:line  <path>  [path reference]`. A literal on a line that holds a request is left out;
  routes of one path under several owners give no reference. A handler-method `used_by` lists none.

- `index/web/Decls`: top-level TS `type`/`interface` declarations and schema consts (`const X = z.object(...)`; the chain
  root must be imported from a schema library in `rules/web/Schemas`) are targets by name. `search` lists them as `path:line  Name  [type]`; `used_by Name`
  lists the declaration row and the web files that use the name (the declaring file, or a file that imports it) as the
  function around the use. An alias `type X = z.infer<typeof S>` (a schema library's `infer`/`input`/`output`) links X and S: `used_by` and `search` of either list both declarations, and `used_by` lists the users of both. The `[component|fn]` kind tag of design B2 is not built. A name declared twice gives no use rows. No type is resolved.
- `index/web/CallTypes`: a request whose call literally names a type (generic argument, annotated result, `z.infer<typeof S>`
  naming S, or a `schema: S` option of the call) carries `type <Name>`; its `used_by` route row gets the tag `[type Name]`, and `used_by Name` lists it.
  Never by field name or shape. A request reached through a wrapper carries none.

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
- A lambda parameter is typed only from the receiver's declared type arguments (see Members). Chained generics
  (`a.get().stream()`) lose the type at the first generic return.
- Types outside the sources (libraries) are known by simple name only: a call into them is tagged
  `outside sources`, or `library supertype` when inherited.
- Overloads are told apart by argument count and by argument types known by name; one fitting overload is tagged
  `overload <signature>`, anything else gets no overload tag.
- A path or constant that is not a literal or a same-file or imported constant gives no route.
- Generated sources are read when their folder is kept by git ignore rules and exists; a route on a generated
  interface is cited at the overriding method.
- Web: only fetch, axios and Angular client calls, React Router and Angular route tables; no dynamic URLs.
- One index per process, one root at a time.
