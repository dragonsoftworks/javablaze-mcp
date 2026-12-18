# javablaze-mcp

**Ask who uses it before you change it.** javablaze indexes a Java codebase from source in seconds, with no
build, no compiler and no classpath, and answers over MCP with exact `file:line` rows: who uses this DTO, what
reaches this route, what this method calls, what runs on its own. It also follows a browser request in your
TypeScript code to the Java route it hits.

    $ ask "used_by OrderService.place(Order)"
    used_by (3)
      src/main/java/shop/OrderController.java:11  OrderController.create(Order)
      src/main/java/shop/OrderListener.java:9  OrderListener.onOrder(Order)
      src/test/java/shop/OrderServiceTest.java:3  OrderServiceTest.places()  [test]

That list is what an agent must also change when it edits `place`. Without it, the agent greps, reads twenty
files and misses the listener.

## Why it is different

- **No build.** It reads source directly, so it works on a checkout that does not compile, a half-finished branch
  or a repo you just cloned. Cold index: 40 ms for a microservice, about 3 s for Kafka UI, about 8 s for ThingsBoard
 . A warm answer takes milliseconds.
- **Exact or silent.** A row is there because the index resolved it. When it cannot settle a call or a route,
  it prints nothing for it: no guesses, no "unknown", no counts of what it missed.
- **Four tools, one row shape.** `search`, `used_by`, `calls`, `entry_points`. Every row is
  `file:line  Subject  [tag]`, so an agent learns the whole interface from four short descriptions.
- **Java and the browser in one answer.** A `fetch`, `axios` or Angular `HttpClient` call is joined to the Spring
  route it reaches, so `used_by GET /api/orders/{id}` lists the frontend code too.
- **Deterministic.** The same checkout gives the same bytes from any folder. Rows are sorted and paths are relative.
- **Measured.** Every release is scored against reference answers on 14 pinned public applications (Spring
  Petclinic microservices, Fineract, Kafka UI, ThingsBoard, Halo, Broadleaf and others). Thirteen score 96.6 to 100;
  the one below the gate is explained under [What it reads](#what-it-reads).

## Quick start

Java 21 or newer.

    mvn -q verify
    claude mcp add javablaze -- java --enable-native-access=ALL-UNNAMED -jar <path>/target/javablaze-mcp.jar mcp <repo>

`<repo>` is the repository root to index; without it the server uses the client's workspace roots. The flag
silences a warning from the bundled tree-sitter natives.

Any MCP client works. To try it without a client:

    java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <repo> "entry_points"

## The four tools

| Tool | Answers | Example |
|---|---|---|
| `search(pattern)` | Where is it: types, members, routes, config keys by name. `*` and `?` match, case-blind. `Type.*` lists members. | `search("Order*")` |
| `used_by(target, depth)` | Who uses a type, method, field, constant, route or config key, walking up to routes and listeners (depth 1 to 5). | `used_by("Order.status")` |
| `calls(target, depth)` | What a method or route handler calls, down to repositories (depth 1 to 3). An interface method lists its implementations. | `calls("OrderController.create(Order)")` |
| `entry_points(filter)` | What runs on its own: routes, listeners, scheduled jobs, UI routes. | `entry_points("scheduled")` |

All tools take `page` (100 rows per page) and `root` (another repository to query). Tags appear only when they
change how far a row is trusted: `depth N`, `test`, `outside sources`, `library supertype`, `ambiguous`.

Ask these before grep for who-uses and where-is questions. grep and Read stay right for source text, string
literals and copying a code pattern.

## Examples

What a handler reaches:

    $ ask "calls OrderController.create(Order)"
    calls (2)
      src/main/java/shop/OrderController.java:11  OrderService.place(Order)
      src/main/java/shop/OrderService.java:9      Order.setStatus(String)  [depth 2]

What runs without being called:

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

Who calls a route from the browser:

    $ ask "used_by GET /api/orders/{id}"
    target  OrderController.get(Long)  src/main/java/shop/OrderController.java:13
    used_by (1)
      web/src/api/orders.ts:11  GET /api/orders/{}

(`ask` stands for `java --enable-native-access=ALL-UNNAMED -jar target/javablaze-mcp.jar ask --source <repo>`.)

## What it reads

- **Java:** classes, members, calls, Lombok-generated members, and framework annotations through rule tables:
  Spring Web, JAX-RS, Kafka and Spring listeners, scheduled jobs, configuration keys.
- **Web code (TypeScript, JavaScript, TSX, JSX):** only to join requests to Java routes. It reads `fetch`, `axios`,
  Angular `HttpClient`, the wrappers around them, React Router and Angular route tables, and the types and
  schemas a request names (TypeScript types, zod, yup, joi, valibot).
- **Not read:** reflection, runtime wiring, string contents as facts, and Vue single-file components. Halo's
  frontend is largely Vue, so its browser requests score low (87 overall); its Java scores 95 to 100.
- **Known misses** are listed one by one in [corpus/LIMITS.md](corpus/LIMITS.md), with the reason each cannot be
  settled by a general rule.

## Add a framework

Framework knowledge lives in tables under `src/main/java/.../rules/`, one per framework (`SpringWeb`, `Jaxrs`).
A table is a list of `Rule` records: the annotation, what it means (`endpoint`, `endpoint-base`, `endpoint-path`),
where it may stand and its HTTP verb and path arguments. One interpreter reads each meaning, so a new framework
is a new table, a fixture and a golden file, not new scanning code. See [ARCHITECTURE.md](ARCHITECTURE.md).

## Scoring

`mvn verify -Pcorpus` clones the pinned applications, scores the index against reference answers, and fails
below 95 or when time grows. See [corpus/README.md](corpus/README.md).

## License

Apache-2.0, see `LICENSE`. `NOTICE` credits the bundled libraries and the MIT-licensed logic ported from
codegraph.
