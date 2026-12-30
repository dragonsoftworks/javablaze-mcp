# javablaze-mcp architecture

javablaze-mcp answers by-name questions about a Java checkout, and the web code that calls it, over MCP. It parses
source only: no build, no classpath, nothing written to disk. The index lives in memory, one per process. A call,
route or edge it cannot settle is left out, never guessed.

## Layers

`model` <- `rules` <- `index` <- `verbs` <- `server`. A layer imports only the ones to its left. Only
`index/web/Syntax` imports `org.treesitter`; only `index` and `rules` import ECJ. ECJ is used through its
`org.eclipse.jdt.internal.compiler` classes, an approved exception to public-API-only: the public API has no
syntax-only parse that gives what the index needs. The ECJ version is pinned; raise it only with the golden answers
unchanged.

- `model`: plain data. `FFile`, `FType`, `FMethod`, `FMember`, `Site` (a call site), `MemberUse`, `TypeUse`, `Route`,
  `Bind` (a field bound to a config key), `TExpr` (a written type expression, unresolved), `Rule`, and the `Corpus`
  and `Bean` interfaces a rule reads. `model/web`: `Request`, `UiRoute`, `WebNode`.
- `rules`: framework knowledge as tables, and the interpreters that read them. No index state.
- `index`: parses files, holds the by-name maps, resolves receivers, checks freshness. `index/web` reads web files.
- `verbs`: the tools. They read the index and write text.
- `server`: `Main` (command line), `McpStdio` (MCP over stdin and stdout), `Session` (the held index), `Prewarm`.

## The index

`SourceIndex.build(root, threads)` lists the files (`Sources`), parses each Java file on a thread pool and assembles
the maps. The parser is ECJ, syntax only, with no bindings. `Extractor` walks one file's tree and keeps its scopes;
`DeclarationReader`, `ExpressionReader`, `CallSites` and `NameUses` turn what it meets into the model.

`Sources` is the one owner of what is read: Java files, configuration files (`ConfigFiles`) and web files, as sorted
relative paths. Hidden folders, dependency folders, other checkouts and what git ignores are skipped. Generated
sources in an ignored build folder are kept, and so is an ignored generated-code folder in the web walk
(`rules/support/GeneratedFolders`).

Stored per file and looked up by simple name:
- types (`FType`: fqn, supertypes, field types, annotations with their values, what fills a field (`Wire`), line range);
- methods (`FMethod`: parameters, return, static, annotations, line and first/last line);
- members (`FMember`: field, enum constant or record component) and their uses (`MemberUse`), stored by identifier;
- call sites (`Site`: name, argument count, written receiver, arguments, enclosing context), including `this(...)`,
  `super(...)`, the `super()` a constructor does not write, and enum constants as constructor calls;
- type uses (in declarations and in bodies), routes, config-bound fields, imports.

### Resolution

A receiver stays a written type expression (`TExpr`). `ReceiverTyping` resolves a call site or member use to at most
one target from the receiver's written type: locals in scope, fields, parameters, imports, supertypes. Resolution runs
at query time and is memoised per site. It is the front of the classes that do the work: `TypeScope`, `WrittenTypes`,
`FieldTypes` and `MemberOwners` (names to types), `TypeArguments` and `CallVariables` (what type variables stand for),
`ExpressionTypes`, `LambdaTypes`, `CallResultTypes` and `LibraryResultTypes` (types of expressions), `CallTargets`,
`MethodSearch`, `NameGuess` and `LibraryValues` (the target of a site), and `Dispatch` (overrides, overloads, and
the bean in a field: `Beans`, `InjectionPoint`, `Qualifiers`).

Type variables go through a `Substitution`. `TypeArguments` builds it from a receiver's type arguments, an inner
type's from those of its enclosing type too, and carries it up through those written on `extends` and `implements`;
`CallVariables` adds a method's own variables, read from the call's arguments: a value, a `Class`, or what a lambda
gives back. Method results, fields and lambda parameters read their
types through it. A lambda and a static generic call also take the type expected where they are written (`Site.wanted`,
`TExpr.LambdaParam`): of a variable, field, return, cast or assignment, or of the parameter they are passed to. A library
type takes the same path as one of the sources: `LibraryTypes` reads the JDK's generic signatures by reflection from the
JVM that runs, a type when a question first meets it, and those of Spring, Reactor, Jackson, JPA and Mockito from
`rules/LibrarySignatures` and the files it gathers. `LibraryMethods` picks the overload; when those left disagree there is no type.
Fields a framework reads by name (`rules/spring/SpringData`, `rules/MapStruct`) use the same typing: a rule gets a
`Bean`, a type with its type arguments that knows its properties, inherited ones included; `index/TypedBean` answers it.
A site with no single target stays unresolved and gives no row. A name declared in a supertype resolves up the
supertype chain to the nearest declaration.

### Web files

Web files (`.ts`, `.tsx`, `.js`, `.jsx`, `.html`, under a folder with `package.json` and no Java build file, and
TypeScript with its templates outside such folders) are listed at build and parsed when a question needs them. `Syntax`
runs tree-sitter queries; only captures become `WebNode`s and the native tree is closed before return. A query's result
depends only on the file text, language and pattern, so `Syntax` keeps it, immutable, per file while that text stands.
`Requests`, `Routes`, `Wrappers`, `Resolve` and `FileInfo` turn nodes into `Request` and `UiRoute` rows. `Resolve`
follows imports by path and name (`paths` and `baseUrl` of the nearest `tsconfig.json`, or `paths` of a
`tsconfig.*.json` in its place or beside it; barrels to a fixed depth) without types; a relative path to no file means the one file that ends in most of it. Inside a file a name means what the innermost block or function
around it binds (`Scopes`), else the top level. What a library declares is TypeScript too: one resource per library
beside `Declarations`, read by the same `Types` as project code, with `Generics` and `Unifier` finding the type
arguments of a call. `Library` holds what a declaration cannot say, such as `inject` and signal queries. Where tree-
sitter has no native library the frontend is off and Java answers do not change.

Config keys (`ConfigKeys`) are read from the files on the first question that names a key. A key is bound by
`@ConfigurationProperties` (nested project types included), `@Value` on a field or parameter, `@Scheduled` and
`@ConditionalOnProperty`.

### Freshness

`Session` holds one `SourceIndex`. On each ask, `Freshness.changed()` stats every held file; a size or time
difference is confirmed by content hash. Every folder the listing entered is compared by time, and only a moved folder
relists the tree. Held files are the Java, web and config files, and the settings that decide what is read and how
imports resolve: build files, `package.json`, `tsconfig` and `jsconfig` files, `.gitignore`. The `.gitignore` paths
between the root and the checkout top are held too (`../.gitignore`), whether or not a file is there.

A change updates the index from the `Snapshot` of the old one:

1. The tree is listed again.
2. A file whose content stands keeps its `Parsed`; the others are parsed.
3. Everything derived from parsed files (the by-name maps, constants, inherited routes) is made again from nothing.
4. `WebFacts` stand when no web file and no setting changed. Otherwise a new `WebFacts` over the same `Syntax` is
   made: the query results it holds stand per web file whose text stands, keyed by path, pattern and a SHA-256 digest
   of the text, and are dropped for files that changed or are gone. `Parses` hands over the parsed TypeScript files
   whose text stands, after clearing the types noted on their nodes, since a type may come from another file.
   Declarations, symbols, requests, routes and joins are made again from nothing.

A `Parsed` is never written to after its parse, and a held query result is never written to. So an update and a build
from nothing give the same answers, and `SessionEditsTest` compares them after each kind of edit.

## Rules as tables

One file per framework in `rules/` (`SpringWeb`, `Jaxrs`), each a `List<Rule>`:

```java
record Rule(String means, List<String> fqns, String httpMethod,
            String httpMethodArg, List<String> pathArgs,
            List<String> unlessOwnerHas, boolean inherited)
```

A rule says what an annotation means (`endpoint`, `endpoint-base`, `endpoint-path`).
`Rules.TABLES` lists the tables and fails at class load when one FQN is in two of them. One interpreter reads each
meaning: `Endpoint` reads the three endpoint meanings, matching an annotation by written name, imports and package.
Code shapes that are not one annotation have their own interpreter: `spring/SpringRules` (routes, `@Value` bindings; `UnitDeclarations` gathers the types and annotations it reads),
`SpringFunctional`, `SpringMounts`, `SpringListeners`, `Lombok` (generated members), `support/GeneratedSources`. Web:
`web/HttpRules` (client calls), `web/ReactRouter`, `web/AngularRouter`, `web/Schemas` (schema libraries),
`web/SignalStore` (signal store members), `web/Fold` (folds a string expression, or gives null). A new framework
is a new table; a new meaning is a new interpreter, never a branch in the index.

## The verbs

`Grammar` parses `<tool> <target> [depth N] [page N]`; `Tool` holds each word, argument and description. In a
written question a `depth` or `page` that cannot be read is said, never taken as part of a name; the MCP server hands
the grammar a parsed call and refuses an argument the tool does not take as given. For `used_by`,
`calls`, `search` and `source` the target may list up to 20 names separated by commas (commas inside (), <> or {} do not
split), and `Type.{a,b}` stands for `Type.a, Type.b`: one name answers as before, but a name that stands for both a
field and a method, or for members of same-named types in different packages, answers each under `== target`; several
answer each name under `== name`, in the asked order, a repeated name once, with the tool's own limits applied to each; an unknown name leaves
the others answered, and more than 10 says so in one line and answers the first 10. `Lookup` owns target resolution (`NamedMembers` finds what a
`Type.member` name stands for) and
how a hit reads; `NotFound` answers a name that resolves to nothing, with `NameRanking` and `NameDistance` choosing the
real names it could mean. A constructor is named `Type(A,B)`, `Type()` or `Type::new` as `Type.<init>(A,B)` is; a nested
type `Outer.Inner(A)` too, and a method that really has that name wins; type arguments written on a parameter are
ignored. A record compact constructor takes the component types; a record without a canonical constructor and a class
without any constructor get an implicit one at the type's line, as targets only, never as `search` rows. A target that
resolves but has no rows answers its own row and an empty section; only an unresolved name is not found: `Not found: X`
is followed by up to five `did you mean  file:line  name` rows of real names from the index. The suggestions come first
from the same member name with other parameters or on another type, keeping a type that shares a camel-case word with
the asked type or is a small edit away, closest first; then the same type or member ignoring case; then a small edit
distance; then a type whose simple name contains the asked type name. When the asked type exists, its own similar
members come before types and the type itself is not suggested; when it has none, `members: search Type.*` stands instead
of names from other types that are only spelled alike; a suggestion never answers for the name asked, and no
suggestion leaves the reply as before. Replies are text rows `file:line  subject  [tags]` in sections of 100 rows
(`Reply`). Neighbouring rows of one section that stand in one file are printed under one line with the path, each as
`:line  subject  [tags]`; a verb hands `Reply` rows as data. A folded `xN` row names its other lines in its tag bracket
as `also :a, :b`, at most five then `+N`; `xN` counts lines. `search` lists members by file, then line; a nested type
reads `Outer.Inner` and its members are named `Outer.Inner.*`, and the `members: search X.*` line stands only in a reply
without a `members` section.

| tool | argument | answers |
|---|---|---|
| `search` | pattern or `@Annotation`, up to 20 comma-separated | types, members, routes, config keys by name; the declarations that carry an annotation |
| `used_by` | method, constructor, type, member, route or key, up to 20 comma-separated; `depth` 1 to 5 | who uses it, level by level, up to routes and listeners |
| `calls` | method, constructor, type, route or web declaration, up to 20 comma-separated; `depth` 1 to 3 | what it calls; calls walk into overrides, and a bodyless method lists its implementations; web code is followed up to the routes it requests |
| `source` | method, constructor, field, type, web declaration, file path or `file:line`, up to 20 comma-separated; no `page` or `depth` | code lines of a method or constructor with its `uses` section, the code of a file or type of up to 200 lines, a longer one's member rows with signatures and doc sentences, or a field's declaration lines; at most 800 code lines per reply |
| `entry_points` | optional word or group | routes, listeners, scheduled methods, UI routes |

A path (whole, or an ending that names one indexed file) gives `source` the file itself, imports too, up to 200 lines
(`Source.SHORT`), else the outline of its top-level types and functions; an outline ends with the call that gives all the
code. A spec, or by its whole path a code file the index leaves out such as an ignored one, has no outline: a long one
gives its first lines and the call for the next. Nothing outside the project is read, links followed. An `.html` template gives its component's row, then a row per landmark (`TemplateOutline`): components and
directives, control flow, `ng-template`, forms and headings; `file.html:120` gives the smallest one around the line. In the outline of a type or file a declaration longer than one
line reads `:first-last`, from the line it is shown at. It gives each type nested in the outlined one a row with its
kind and member count (no anonymous or local ones), leaves out record accessors nobody wrote, and reads the entities in
a doc sentence as their characters.

`used_by` and `source` end with a count of the tests that reach their target; `tests` (`TestsOf`, `Tests`) lists them and `TestRun` gives the commands that run them. `JavaTests` walks up from the target through main callers and
test helpers, and through the routes that `TestRequests` finds Java tests to request; `WebTests` finds spec files. A test
that mocks a service in between is still listed for the code behind it.

`unused` is a question of `ask` only. `Unused` lists what has no use: `UnusedUse` finds the resolved uses,
`UnusedRules` holds what is left out because a framework reaches it, and `UnusedText` the names and paths written in
strings, templates and resources. In doubt a declaration is left out.

`search`, `used_by` and `source` also take an Angular element or attribute selector, or a pipe's name, and answer for
the class; a declaration of exactly that name wins.

A field's users include the call sites of its Lombok getter, setter and builder method.

## The web join

`index/web/Join` joins `Request`s to Java `Route`s.

- A request is a verb and a path folded from the code. A part that does not fold is a wildcard; a request whose verb
  or path cannot be read gives no row. A choice (`a ? b : c`, `??`, `||`, a local assigned again) gives each value the
  code may have there, a few at most (`Fold`), and each is a request; an unknown base beside a known one of this origin
  counts for nothing. String constants in scope or imported fold to their literal; so do
  enum members, calls of a function that returns an expression or a branch of them with destructured
  properties and defaults, literal `.join`, `.concat`, `.replace`, bracket chains and `new URL`.
- A class member folds to what gives it its value (`Classes`, `PlaceScope`): its initializer, the one assignment in the
  constructor, a getter with one returned expression, a static, a base class member, or an injected token (`Tokens`:
  its factory, else the one value provided). A member assigned more than once is unknown. A request in a base class
  is read once for each concrete subclass. An unknown leading part from outside the function counts as a base URL.
- `Nodes` says which node, in which file, an expression stands for: through names, aliases, destructuring with defaults,
  members, fields and injected tokens. `PlaceScope` folds what it finds. A generated client method is a wrapper
  definition, so its callers send.
- A function that returns others which send a path it is given (`createApi(path)`) is a wrapper as well (`Factories`): its
  call is the request, one for each function it makes. A call whose path is not known at all gives none.
- `Clients` tells what a call goes to: axios or an instance of it by name, or a field. A field is a client by its type
  (`HttpClient`, `AxiosInstance`) or by its value: `axios.create(...)`, an instance, or a constructor parameter, which
  holds what `super(...)`, the code that makes the class, or its default gives it. A base that is not found is left out;
  but an instance whose `baseURL` is a constructor parameter that nothing gives a readable value sends nothing, and so
  does a function parameter typed `AxiosInstance`, whose base is not known.
- `Interceptors`: where an Angular app registers an interceptor that sends every request on as
  `req.clone({ url: prefix + req.url })`, also through clones, aliases, destructuring, branches and helpers of its file
  or class, the URLs of its `HttpClient` and `httpResource` calls get each prefix it may put. `InterceptorBody` walks
  the body for a URL that is a path; `UrlTest` works a condition out on sample URLs, and one that tells paths from
  hosts takes the side a path takes. An interceptor that may skip a URL without a host, a prefix that cannot be read or is another host, or a URL that starts with a host or an
  unknown base changes nothing. With several apps in a project it acts below its own app's folder only.
- A route matches when the verb and segment count agree and no literal segment faces a different literal. The route
  with the most agreeing literal segments wins. Routes of one verb and path that tie are all joined; a tie between
  different paths gives no edge.
- A client method that sends only when called (`this.request({path, method})`) is a wrapper: its callers are the
  requests. A parameter may give its verb (`request(method, url)`): a call that states it carries the type it names.
  A wrapper reached through another wrapper is followed to a fixed depth (`Wrappers.DEPTH`), with a cycle stop. A call `x.m()`
  reaches a class method when `x` has a stated or injected type, or is bound to `new Cls(...)`, an object literal of
  such values, or the result of a function returning one; it reaches a function held by a top-level constant object
  `x`. Any other receiver gives no edge.
- A generated client operation (axios or Angular HttpClient) is a definition, not a request: its
  class method is the wrapper and its calls are the requests. An import that lands in missing build output resolves to the one source file the
  `package.json` entries name.
- `index/web/PathRefs`: a string literal that equals a route path is a reference with the verb unknown, listed under
  that route's `used_by`. A path shared by routes of different owners gives none.
- `index/web/Decls` and `CallTypes`: top-level TypeScript types, interfaces and schema consts (zod, yup, joi,
  valibot, imported from the library) are targets by name. A request whose call literally names a type (generic
  argument, annotated result, `schema:` option) carries it; nothing is typed by field name or shape.

Edges sort by request, then route.

## Determinism

Rows sort by file, then line; edges and sections sort by fixed keys; the file list is sorted. Paths are relative to
the root, so the same checkout gives the same bytes from any folder. Goldens in `src/test/resources/golden` fix the
text of every verb on the fixtures.

## The scorer

A test-side harness (`corpus/`, profile `-Pcorpus`; reference in `corpus/README.md`) scores the index against truth
rows on public applications pinned by commit. An app under the gate, or slower than its baseline, fails. Misses that no general rule can settle are
recorded in `corpus/LIMITS.md`. Plain `mvn verify` never runs it.

## Limits

- A receiver is typed from locals, fields, parameters, imports, supertypes and written type arguments. Of generic
  library code the JDK's public types and those written in `rules/LibrarySignatures` are followed; a receiver of a known type that lacks the method gives no row.
- Other types outside the sources are known by simple name only.
- Overloads are told apart by argument count and argument types, literals and promoted arithmetic and unary
  expressions included, with primitive widening before boxing and varargs last; a call whose argument types leave
  several is unresolved.
- A path or constant that is neither a literal nor a same-file or imported constant gives no route.
- Generated sources are read when their folder is kept by the ignore rules.
- Web: `fetch`, `axios`, Angular client and `httpResource` calls, React Router and Angular route tables; no dynamic URLs; no Next.js file routes; no Vue.
- Angular guards are named, not judged; one that cannot be read, or a spread that may hold one, prints `unread`.
- `search @Name` matches an annotation as it is written: the simple name, or the full name only where the code has it.
- Test files give callers and type users, tagged `[test]`. A name only Java test code has is resolved on test types by
  `used_by`, `calls` and `source`; `source` also takes the path of a test file. `used_by` then walks test call sites
  only, without web, route or listener rows, while `calls` follows into main code. `search` lists test types, and for a
  dotted pattern their members, in a last section `tests`, tagged `[test]`.
- One index per process, one root at a time.
