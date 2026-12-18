# javablaze-mcp

Fast by-name Java source index, served over MCP. It reads Java source directly, with no build,
compiler or classpath, and answers with `file:line` rows to open. Web frontend code is read only
enough to join browser requests to the Java routes they call.

## Build and install

    mvn -q verify

That runs the tests and writes the self-contained jar at `target/javablaze-mcp.jar`.
Java 21 or newer is required. The jar needs at least 512 MB of heap.

Register it with Claude Code:

    claude mcp add javablaze -- java --enable-native-access=ALL-UNNAMED -jar <path>/target/javablaze-mcp.jar mcp <repo>

`<repo>` is the repository root the server indexes; without it the server uses the client's
workspace roots, or the working directory. `--enable-native-access=ALL-UNNAMED` silences the
warning from the bundled tree-sitter natives.

## Command line

    javablaze-mcp --version
    javablaze-mcp --help
    javablaze-mcp ask --source <root> [--timing] "<question>"
    javablaze-mcp mcp [<dir>]

`ask` answers one question on stdout and exits, without MCP. `<question>` is written as a tool
call (`search Order*`, `used_by OrderService.place(Order) depth 3`, `entry_points`).
`--timing` prints the answer time on stderr.

## Tools

Every reply is text. Rows are two-space indented `file:line`, two spaces, then the thing found;
a section prints its label and row count on the line above. A row has no tag when the match is
typed. Tags appear only when they change how far the row is trusted: `depth N` (found N hops
away), `test` (test code), `outside sources`, `library supertype`, `ambiguous` (a call site
that could bind to more than one declaration). A missing row means not found by name, not that
nothing exists.

- `search(pattern)` — where is it: type, member, route or config key by name. `*` matches any run
  and `?` one character, case-blind. `Type.*` lists the members of a type. Examples:
  `search("Order*")`, `search("Order.*")`.
- `used_by(target, depth)` — who uses a method, type, `Type.CONSTANT`, `Type.field`, route or config key,
  walking upward. Use it before changing a DTO or entity: `used_by("Order")` lists the code that
  must carry a new field, `used_by("Order.status")` the readers and writers of one field. A route
  such as `used_by("GET /orders/{id}")` also lists the frontend code that calls it.
  Depth defaults to 1, capped at 5. With depth, users of users are followed up to routes and
  listeners. Examples: `used_by("GET /orders/{id}")`, `used_by("Order.STATUS")`, `used_by("Order.total")`.
- `calls(target, depth)` — what a method or route handler calls, down to repositories. Depth
  defaults to 3, capped at 3. An interface method lists its implementations. Example:
  `calls("OrderController.create(Order)")`.
- `entry_points(filter)` — routes, listeners, scheduled jobs and UI routes. An optional filter
  matches the rows; a group name (`routes`, `listeners`, `scheduled`, `ui routes`) selects that
  whole group. Example: `entry_points()`.

All tools also take `page` (integer, 100 rows per page) and `root` (a repository root to query
instead of the server root).

Ask these before grep for who-uses and where-is questions. grep and Read stay right for source
text, string literals and copying a pattern.

## Worked example

From the `spring-shop` fixture (Spring controller, Kafka listener, scheduled jobs):

    $ java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <checkout> "used_by OrderService.place(Order)"
    used_by (3)
      src/main/java/shop/OrderController.java:11  OrderController.create(Order)
      src/main/java/shop/OrderListener.java:9  OrderListener.onOrder(Order)
      src/test/java/shop/OrderServiceTest.java:3  OrderServiceTest.places()  [test]

    $ java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <checkout> "used_by Order"
    used_by (7)
      src/main/java/shop/OrderController.java:9  OrderController.get(Long)
      src/main/java/shop/OrderController.java:11  OrderController.create(Order)
      src/main/java/shop/OrderListener.java:9  OrderListener.onOrder(Order)
      src/main/java/shop/OrderRepository.java:3  OrderRepository
      src/main/java/shop/OrderRepository.java:4  OrderRepository.findByStatus(String)
      src/main/java/shop/OrderService.java:9  OrderService.place(Order)
      src/main/java/shop/OrderService.java:10  OrderService.find(Long)

    $ java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <checkout> "search Order.*"
    members (5)
      src/main/java/shop/Order.java:10  Order.setStatus(String)
      src/main/java/shop/Order.java:6  Order.id
      src/main/java/shop/Order.java:7  Order.status
      src/main/java/shop/Order.java:8  Order.getId()
      src/main/java/shop/Order.java:9  Order.getStatus()

    $ java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <checkout> "calls OrderController.create(Order)"
    calls (2)
      src/main/java/shop/OrderController.java:11  OrderService.place(Order)
      src/main/java/shop/OrderService.java:9  Order.setStatus(String)  [depth 2]

    $ java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <checkout> entry_points
    routes (2)
      src/main/java/shop/OrderController.java:10  POST /orders -> OrderController.create
      src/main/java/shop/OrderController.java:8  GET /orders/{id} -> OrderController.get
    listeners (1)
      src/main/java/shop/OrderListener.java:8  KafkaListener -> OrderListener.onOrder(Order)
    scheduled (3)
      src/main/java/shop/PurgeJob.java:8  Scheduled -> PurgeJob.run()  cron=0 0 * * * *
      src/main/java/shop/RateJob.java:7  Scheduled -> RateJob.poll()
      src/main/java/shop/RateJob.java:9  Scheduled -> RateJob.sweep()  fixedDelayString=${shop.delay:10}

From the `orders-web` fixture (Spring controller and TypeScript client):

    $ java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <checkout> "used_by GET /api/orders/{id}"
    target  OrderController.get(Long)  src/main/java/shop/OrderController.java:13
    used_by (1)
      web/src/api/orders.ts:11  GET /api/orders/{}

## What it reads

Java source (and Lombok-generated members), Spring, JAX-RS and similar framework annotations
through rule tables, and web frontend code only to join its requests to Java routes. It does not
read string literals as facts, runtime wiring, reflection, or non-Java files other than config keys.

## Adding a framework

Framework knowledge lives in rule tables under `src/main/java/.../rules/`, one table per
framework (`SpringWeb`, `Jaxrs`, and so on). A table is a list of `Rule` records
(`model/Rule.java`): each names what annotations mean (`endpoint`, `endpoint-base`,
`endpoint-path`), their FQNs, where they may stand, the HTTP verb or verb argument, path
arguments, and whether the rule is inherited by an overriding method. One annotation belongs to
exactly one table, checked at load by `Rules.checked`. One interpreter per meaning reads the
tables, so a new framework is a new table, not new scanning code.

## Corpus scorer

`mvn verify -Pcorpus` scores the index against reference answers on pinned applications. See
[corpus/README.md](corpus/README.md). `corpus/LIMITS.md` lists the scores the truth makes unreachable.

## Output rule

The server says only what it knows, as concisely as possible. Nothing else is printed: no
unknown words, no hole or failure counts, no empty sections, no "off" or "missing" lines. A
repository without frontend code prints exactly what it prints without the frontend code. A tie
or an unreadable part gives no row or edge.

## License

Apache-2.0, see `LICENSE`. `NOTICE` carries the MIT licence for the logic ported from codegraph
in `index/ReceiverTyping.java`.
