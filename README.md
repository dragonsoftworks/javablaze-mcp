<p align="center">
  <img src="docs/logo.jpg" alt="javablaze" width="420">
</p>

<h1 align="center">Blazing fast, build-free Java code facts via MCP for coding agents</h1>
<p align="center">
  Exact <code>file:line</code> answers for Java (Spring, JAX-RS) and the web code that calls it, straight from source, with no project build.
</p>

## Why javablaze?

When a coding agent needs to change a Java codebase, it discovers structure the slow way: `grep`, `glob` and
`Read`, one file at a time, rebuilding who calls a method, which route reaches a DTO and which listener fires on an
event. On a real multi-module repo that burns dozens of tool calls, and it still misses the listener or the
frontend call.

**Generic code tools do not know Java.** A language server or a generic code graph needs a compiling project and a
resolved classpath, or it falls back to text matching. Either way it sees classes and calls, not what a Spring
application *is*: which methods run on their own, which route reaches a DTO, which getter Lombok wrote.

**`javablaze` is built for Java and its frameworks, and for speed.**
- **Framework-aware.** It knows Spring Web and functional routes, JAX-RS, `@KafkaListener` and Spring event
  listeners, `@Scheduled` jobs, `@Value` and configuration keys, and Lombok-generated members. Routes, listeners and
  jobs are entry points, and `used_by` walks up to them.
- **Full stack.** A `fetch`, `axios` or Angular `HttpClient` call in your TypeScript is joined to the Java route it
  reaches, so one answer covers the backend and its frontend callers.
- **Fast, with no build.** It parses Java syntax with the Eclipse compiler and web files with tree-sitter: no
  bindings, no classpath, no compile. A checkout that does not build still answers. Cold index in seconds, warm
  answers in milliseconds.
- **Exact or silent.** Every row carries a `file:line`. When it cannot settle a call or a route it prints nothing
  for it: no guesses, no placeholders. The same checkout gives the same bytes every time.

### Benchmarks

We asked Claude Sonnet the same question twice per row: once with javablaze, once with only `Read`, `Grep` and `Glob`. Each cell reads **javablaze** vs grep.

| App | Stack | Files | Cold indexing time | Warm ask | Question | Tool calls | Time | Tokens |
|---|---|---|---:|---:|---|---|---|---|
| [halo](https://github.com/halo-dev/halo) | Spring WebFlux, Vue | 1,440 Java, 964 TS, 418 Vue | 4.2 s | 6 ms | If I change `PostSpec.getOwner`, what calls it and which routes and listeners reach it? | **1** vs 21 | **15 s** vs 49 s | **28k** vs 173k (**-84%**) |
| | | | | | If I change `FileUtils.checkDirectoryTraversal`, what calls it, and which routes and listeners reach it? | **2** vs 31 | **18 s** vs 59 s | **48k** vs 250k (**-81%**) |
| [kafka-ui](https://github.com/kafbat/kafka-ui) | Spring, React | 1,161 Java, 916 TS | 2.3 s | 4 ms | Before I change `KafkaCluster.getOriginalProperties`, what calls it and which routes and listeners reach it? | **2** vs 22 | **16 s** vs 38 s | **46k** vs 152k (**-70%**) |
| [thingsboard](https://github.com/thingsboard/thingsboard) | Spring, Angular | 7,001 Java, 2,307 TS | 8.0 s | 40 ms | Before I change how API keys are saved, what calls `ApiKeyServiceImpl.saveApiKey`, and which routes and listeners reach it? | **1** vs 9 | **21 s** vs 22 s | **24k** vs 75k (**-68%**) |
| [fineract](https://github.com/apache/fineract) | Spring | 7,482 Java | 2.3 s | 29 ms | If I change how percentage-based charges are detected, what calls `ChargeCalculationType.isPercentageBased`, and which routes and listeners reach it? | **3** vs 14 | **21 s** vs 34 s | **111k** vs 139k (**-20%**) |
| [broadleaf](https://github.com/BroadleafCommerce/BroadleafCommerce) | Spring | 2,983 Java | 0.7 s | 10 ms | If I change how categories are loaded, what calls `CategoryDao.readCategoryById`, and which routes and listeners reach it? | **3** vs 10 | **15 s** vs 23 s | **43k** vs 59k (**-27%**) |
| [openlmis-requisition](https://github.com/OpenLMIS/openlmis-requisition) | Spring | 672 Java | 0.3 s | 1 ms | If I change the permission check, what calls `BaseRequisitionController.checkPermission`, and which routes and listeners reach it? | **3** vs 10 | **15 s** vs 24 s | **57k** vs 77k (**-26%**) |

## Support & maturity

**Well-supported & tested**
- **Java backends (no build required):** Spring Web (MVC, functional routes), JAX-RS, Spring and Kafka listeners,
  `@Scheduled`, `@Value` and configuration keys, Lombok-generated members, multi-module Maven and Gradle layouts.
- **Web frontends (TypeScript, JavaScript, TSX, JSX):** who uses a type, class, function, member or component, templates
  included; what a declaration calls; its source; and the browser requests joined to Java routes.
  `fetch`, `axios`, Angular `HttpClient` and `httpResource`, the wrappers and generated clients around them, React Router
  and Angular route tables, and the types and schemas a request names (zod, yup, joi, valibot).

**Partial / not read**
- **Vue:** `.vue` single-file components are not read; their requests are recorded misses.
- **Out of scope:** reflection, runtime wiring, string contents as facts, dynamic URLs, and types from outside the
  sources (known by simple name only).

## Platforms

| Platform | Supported |
|---|:---:|
| macOS | ✅ |
| Linux | ✅ |
| Windows | ✅ |

## See it in action

Two questions cover most pre-change discovery.

#### `used_by` — who is affected if I change this
```text
$ ask "used_by OrderService.place(Order)"
used_by (3)
  src/main/java/shop/OrderController.java:11  OrderController.create(Order)
  src/main/java/shop/OrderListener.java:9  OrderListener.onOrder(Order)
  src/test/java/shop/OrderServiceTest.java:3  OrderServiceTest.places()  [test]
```

#### `used_by` on a route — who calls it, including the browser
```text
$ ask "used_by GET /api/orders/{id}"
target  OrderController.get(Long)  src/main/java/shop/OrderController.java:13
used_by (1)
  web/src/api/orders.ts:11  GET /api/orders/{}
```

#### `entry_points` — what runs without being called
```text
$ ask "entry_points"
routes (2)
  src/main/java/shop/OrderController.java:10  POST /orders -> OrderController.create
  src/main/java/shop/OrderController.java:8   GET /orders/{id} -> OrderController.get
listeners (1)
  src/main/java/shop/OrderListener.java:8     KafkaListener -> OrderListener.onOrder(Order)
scheduled (3)
  src/main/java/shop/PurgeJob.java:8          Scheduled -> PurgeJob.run()  cron=0 0 * * * *
  src/main/java/shop/RateJob.java:7           Scheduled -> RateJob.poll()
  src/main/java/shop/RateJob.java:9           Scheduled -> RateJob.sweep()  fixedDelayString=${shop.delay:10}
```

(`ask` stands for `java --enable-native-access=ALL-UNNAMED -jar javablaze-mcp.jar ask --source <repo>`.)

## Quick start (MCP)

### 1. Requirements

- **JDK 21 or later.** Nothing else: no Node.js, no project build, no cached dependencies.

### 2. Download `javablaze-mcp.jar`

Download `javablaze-mcp.jar` from the [latest release](https://github.com/dragonsoftworks/javablaze-mcp/releases/latest) and save it anywhere, for example
`~/tools/javablaze-mcp.jar`. It is one self-contained file.

```sh
java -jar ~/tools/javablaze-mcp.jar --version
```

To build it yourself instead, run `mvn -q verify` in a clone of this repository; the jar lands in `target/`.

### 3. Add javablaze MCP to your AI assistant

The examples assume the jar is at `~/tools/javablaze-mcp.jar`. Use your own path; it must be absolute or start with `~`.

javablaze works on the project you have open, so you add it once and it follows you from project to project. To pin it
to one repository instead, add that repository's path at the end of the command (for example `mcp ~/code/my-app`).

**Claude Code**: run this once in a terminal.

```sh
claude mcp add --scope user javablaze -- java --enable-native-access=ALL-UNNAMED -jar ~/tools/javablaze-mcp.jar mcp
```

Check with `claude mcp list`, or type `/mcp` inside Claude Code. `javablaze` should show as connected.

**Codex**: run this once in a terminal.

```sh
codex mcp add javablaze -- java --enable-native-access=ALL-UNNAMED -jar ~/tools/javablaze-mcp.jar mcp
```

Check with `codex mcp list`, or type `/mcp` inside Codex. The same server can be written by hand in
`~/.codex/config.toml`:

```toml
[mcp_servers.javablaze]
command = "java"
args = ["--enable-native-access=ALL-UNNAMED", "-jar", "/Users/you/tools/javablaze-mcp.jar", "mcp"]
```

**Cursor and other stdio clients**: add the server to the client's MCP settings file (Cursor: `.cursor/mcp.json`).

```json
{
  "mcpServers": {
    "javablaze": {
      "command": "java",
      "args": ["--enable-native-access=ALL-UNNAMED", "-jar", "/Users/you/tools/javablaze-mcp.jar", "mcp"]
    }
  }
}
```

The `--enable-native-access` flag silences a warning from the bundled tree-sitter natives.

To cap its memory, add `-Xmx512m` before `-jar`, or `-Xmx1g` for a repository above a million lines. A cap that is too
small ends the server.

### 4. Instruct your AI assistant to use it (optional)

The server already sends the assistant short usage instructions, but a line in your project's instruction file makes it
reach for javablaze first. Add this to `CLAUDE.md` (Claude Code), `AGENTS.md` (Codex and others) or your Cursor rules:

```markdown
## Reading code
For .java, .ts and .html files, tests too, ask the `javablaze` tools instead of the shell, several names in one call:
- `cat F` -> `source F`; `sed -n '10,80p' F` -> `source F:10-80`; `grep -n 'class X'` -> `source X`
- `grep -rn X` -> `used_by X`; `grep 'new X('` -> `used_by X::new`; `find -name '*X*'` -> `search *X*`
- before a change: `used_by` who uses it, `calls` what it runs; after it: `tests` which tests to run, and the command
Shell grep is for a word inside texts and strings, and for other files. A missing row means "not found by name", not
"does not exist".
```

An agent that starts from a brief uses the tools most when the brief opens with calls that are ready to run, rather than
with advice. Name the code to change, one example to copy, and the tests to extend with their fixtures:

```markdown
Reading code: always pass root=/path/to/the/worktree. Make these calls first, all in one message:
- source target="OrderMapper.toSummary, OrderRepository.search"  (the code to change)
- source target="web/src/app/cart/cart.component.ts:25-50"  (an example to copy)
- source target="OrderRepositoryTest, TestShop"  (the tests to extend and their fixtures)
- used_by target="OrderSummary, OrderRepository.search"
After that, never run grep, sed, cat, head or find on a .java, .ts or .html file, in the shell either.
```

Some agents do nearly all their work in the shell and forget the tools. Give those the same questions as a shell
command: put `java -jar javablaze-mcp.jar ask --source . "$1"` in a script, here `jb`, and end the brief with

```markdown
`jb` is javablaze in the shell:
- `sed -n '10,80p' F`; `cat G` -> `jb 'source F:10-80, G'`; `grep -n 'class X'` -> `jb 'source X'`
- `grep -rn X` -> `jb 'used_by X'`; `grep 'new X('` -> `jb 'used_by X::new'`; `find -name '*X*'` -> `jb 'search *X*'`
- which tests, and how to run them -> `jb 'tests X'`
The one exception is a word inside texts and strings. For other files use the shell as you like.
```

## MCP tools

Six tools, one row shape: `file:line  Subject  [tag]`, 100 rows per page (`source` returns code lines instead and
caps a reply at 800 code lines). Neighbouring rows of one file name it once:

```
used_by (3)
  frontend/a/inbox.page.html:97  InboxPage  [template]
  frontend/a/connections.page.ts
    :33  connections.page.ts
    :58  ConnectionsPage  [template]
```

| Tool | When to use it | Example |
|---|---|---|
| `search` | Where is it: types, members, routes and config keys by name. `*` and `?` match, case-blind; `Type.*` lists members (`Outer.Inner.*` those of a nested type; test types, and for a dotted pattern their members, stand in a last `tests` section), `app.mail.*` lists config keys and the fields they bind; `@Scheduled` lists the declarations that carry the annotation, a library's too. Up to 20 patterns may be comma-separated. | `search("Order*")` |
| `used_by` | Before changing a type, method, constructor, field, constant, route or config key: who uses it, level by level up to routes and listeners (`depth` 1 to 5). A test helper or test type works too, for a name main code lacks. A last line counts the tests that reach the target and gives the `tests` call that lists them. A constructor is `Type(A,B)`, `Type()` or `Type::new`; up to 20 names may be comma-separated. | `used_by("Order.status")` |
| `calls` | What a method, constructor or route handler calls, down to repositories (`depth` 1 to 3). An interface method lists its implementations. A TypeScript function or class member works too, up to the Java routes its requests reach. A test works too, for a name main code lacks. A constructor is `Type(A,B)`, `Type()` or `Type::new`; up to 20 names may be comma-separated. | `calls("OrderController.create(Order)")` |
| `source` | Read the source of a method, constructor, field or type: declaration lines with annotations and Javadoc, a `uses` section for fields of its own type it reads or writes, interface implementations, the code of a type of up to 200 lines, or a longer type's members with their signatures and first doc sentence (an Angular class also its selector or pipe name, template and styles); the same for TypeScript declarations; how many tests reach what it shows; a file path gives the whole file with its imports up to 200 lines, a spec too, else its outline, for an Angular `.html` template its components, control flow, forms and headings with their lines and the call for all its code; in an outline a longer declaration reads `:first-last` and each nested type is one row. Java test code answers, tagged `[test]`, for a name main code lacks or the path of a test file. `Order.java:120` or `Order.java:120-140` gives the member or short type on those lines; a name several types share lists them. Up to 20 names may be comma-separated; no `page` or `depth`. | `source("OrderService.place(Order)")` |
| `tests` | After a change: the test classes and Angular specs that reach some names or files, also through helpers, other code or by requesting a route: `[through POST /orders]`. Up to 20 names or paths get one answer, each test once, the nearest first, 20 a page, then the Maven, Gradle or Angular commands that run the tests listed. | `tests("Order.place, src/app/cart.page.ts")` |
| `entry_points` | What runs on its own: routes, listeners, scheduled jobs, UI routes. Angular routes name their guards, `[guard signedInGuard]`, with `unread` for one that cannot be read, and `not mounted` for a table no app in the sources mounts. Takes an optional filter word, which finds these tags too. | `entry_points("scheduled")` |

`ask --source <repo> unused` lists the Java declarations nothing uses, those only tests use, and, when the repo has web
code, the routes nothing in it calls; `unused com.shop.orders` keeps to a package or a type. It leaves out whatever a
framework, a mapper, a string or a resource file may reach, so a row is a strong hint and a missing row says nothing. A
route can still be called from outside, as a webhook is: check before you delete.

An Angular selector (`app-row`, `appIcon`) or a pipe name stands for its class in `search`, `used_by` and `source`.

All tools take `root` (another repository to query). All except `source` take `page`. A tag prints only where it changes
how far a row is trusted: `depth N`, `test`, `outside sources`, `library supertype`, `ambiguous`. An `xN` row names its
other lines in the bracket as `also :a, :b`, at most five then `+N`. Several comma-separated targets on `used_by`,
`calls`, `search` or `source` (up to 20, commas inside (), <> or {} not splitting) each answer under `== name`; one
target answers as before, except that a name standing for both a field and a method, or for members of same-named types
in different packages, answers each under `== target`. `Order.{place,cancel}` names several members of one type. A name not found prints
`Not found: X` and up to five `did you mean  file:line  name` rows of real names from the index: same member name with
other parameters or on a related type (sharing a camel-case word or a small edit away, closest first), same type or
member ignoring case, then a small edit distance, then a type whose name contains the asked type name; for a route, the
routes that share most of its path. A suggestion never answers for the name asked.
When the type is real and has nothing like the member, the reply names the `search` that lists its members; a path to a
file that has no outline is answered with a hint to read it directly.

Ask these before `grep` for who-uses and where-is questions, and use `source` for a known method, field or type.
`grep` and `Read` stay right for other source text, string literals and copying a code pattern.

## Further reading

- [ARCHITECTURE.md](ARCHITECTURE.md): layers, the index, rules as tables, the web join, determinism.
- [corpus/README.md](corpus/README.md): the scorer, the pinned applications and the gate (`mvn verify -Pcorpus`).
- [corpus/LIMITS.md](corpus/LIMITS.md): every recorded miss and why.

## Author & Licence

[Dimitrios Bouzoukas](https://github.com/imbacraft) (Dragon Softworks).

Apache-2.0, copyright 2026 Dimitrios Bouzoukas (Dragon Softworks). 
See [LICENSE](LICENSE), [NOTICE](NOTICE) and [THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md) for the bundled libraries.