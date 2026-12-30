# Known limits of the corpus truth

Rows the index reports or misses that no general rule can settle, or where the truth itself is not the target.

| app | group | shape | count | reason |
|---|---|---|---|---|
| piomin-kafka | listeners | `@KafkaListener` on a method | 2 | The truth keeps only event-topic consumers and jobs; a broker listener has no row there, so each correct row scores as extra. |
| lakeside | listeners | JMS message consumer (`@JmsListener`) | 5 | Same: the truth has no row for broker listeners. |
| ecommerce-ms | listeners | `@KafkaListener` on a method | 3 | Same: the truth has no row for broker listeners. |
| thingsboard | listeners | `@Scheduled` method whose timing is a placeholder with no default (`"${key}"`) | 17 | The truth keeps no row when the schedule's placeholder has no default; the index reports every `@Scheduled` method as a scheduled entry point. |
| fineract | lombok-accessor, lombok-builder, lombok-chain | Call to a Lombok-generated accessor, builder or the result chained from one | not counted | The `calls` truth is Lombok-aware (see below) for the queries the oracle re-run covers; in the rest (the sampled queries whose method the Lombok-aware run did not list) the truth stays Lombok-blind, so these correct index rows can score as extra. |
| fineract | overload-arity | Call to one of several same-arity overloads, distinguished only by argument type | 5 | The truth does not bind same-arity overloads and omits the call site; the index picks an overload by argument type. Resolution is owned by `index/ReceiverTyping`. |
| fineract | enum-constant-receiver | Method call on an enum constant or bare static constant (`Type.CONSTANT.m()`, `CONSTANT.m()`) | 14 | The constant's type is not resolved, so the call misses. Fixing it needs receiver typing and field facts from `index/ReceiverTyping` and `index/SourceIndex`. |
| fineract | lambda-param-receiver | Method call on a lambda parameter | 3 | A lambda parameter is typed only when its type follows from written types, project code or a library method with known signatures (the JDK, `rules/LibrarySignatures`); elsewhere its calls are not resolved. Owned by `index/ReceiverTyping` and `index/SourceIndex`. |
| fineract | chained-generic-receiver | Method call chained on the result of a call whose return type is generic or outside the sources | 1 | The receiver type is lost at the call result. Owned by `index/ReceiverTyping`. |
| thingsboard, halo, kafka-ui | callers | lambda parameter of a chained call (`Mono.usingWhen(...).map(x -> ...)`) | not counted | The element type passes through a generic method without known signatures: those of the JDK are known, of `Mono` and `Flux` the usual ones in `rules/LibrarySignatures`. |
| openlmis-requisition, thingsboard | callers | call on a type whose Lombok-generated getter or setter overrides an abstract or interface method (`@Getter`, `@Data`) | 4 and 2 | The truth does not see the generated member, so it credits the ancestor declaration; the index credits only the receiver's own (generated) declaration. |
| openlmis-requisition | callers | static call to one of several same-arity overloads where an argument is itself a call result (`f(null, g(x))`) | 1 | The truth omits the call site; the index binds the overload by the argument types it knows. Owned by `index/ReceiverTyping`. |
| halo | callers | `used_by Type.m` where `m` is declared only in a supertype and the call is on `Type` itself | 1 | The truth keys `Type.m` by the declarations of the classes named `Type`; a call on a class of that name that inherits `m` is a correct caller but has no row there. |
| halo | callers | `used_by Type.m` where an inherited target's call receiver is a lambda parameter of a chained generic call (`mono.map(T::new).flatMap(x -> ...)`) whose static type is a sibling of `Type` | 1 | The parameter's type is lost through the chain, so the receiver is unknown and is kept. Owned by `index/ReceiverTyping`. |
| kafka-ui | calls | call in a lambda body or a method reference (`doOnEach(sig -> audit(...))`, `.map(Mapper::toDto)`) | 4 | The truth engine puts lambda bodies under a lambda id and does not record method references as calls, so these correct index rows score as extra. |
| kafka-ui | calls | call on a `var` local initialized from a call result (`var serde = serdes.serdeForName(...).orElseThrow(...)`) | 3 | The truth engine does not type the local and omits `serdeForName`, `canSerialize` and `serializer`; the index resolves them, so they score as extra. |
| kafka-ui | calls | call inside a conditional expression (`x != null ? new C(x.m(), x.n()) : null`) | 2 | The truth engine does not record calls made inside the conditional expression; the index reports them, so they score as extra. |
| halo, broadleaf, thingsboard | calls | method a subtype overrides (`calls TokenBasedRememberMeServices.processAutoLoginCookie`) | not counted | The index follows the overriding methods and lists what they call; the truth stops at the method asked about, so these correct rows score as extra. |

## Fineract `calls` truth is Lombok-aware

Built a scratch copy of the pinned checkout with Gradle (Avro and QueryDSL generated; QueryDSL ran against a local PostgreSQL instead of a container), delomboked each module with its compile classpath (31 of 31 modules with sources; 5673 of 5677 files, the 4 missing are the Gradle plugin module), and ran the old engine on the delomboked tree. The 200 sampled `calls` queries keep their rows; every row the Lombok-aware run adds is merged in, none is removed (3 old rows the run did not list are real calls and stay). 48 of the 200 queries were not in the new run's sample and stay Lombok-blind.

## kafka-ui `request` misses (71 truth rows, 1 hit)

Truth: `corpus/tools/requests.mjs` (spec operations + TypeScript AST call sites). All 70 misses have one cause: generated-client call not seen. The call is `<x>ApiClient.<operationId>()` on a singleton built in `lib/api.ts` from classes of `generated-sources`, which exists only after the generator ran, so the index finds no request and no route to join. Example: `frontend/src/lib/hooks/api/roles.ts:8` -> `GET /api/authorization`. Wrapper/base URL, template or concat path, dynamic path, wrong truth: 0 rows. The one hit is the direct `fetch('/api/config/relatedfiles')`.

## halo and thingsboard `request` truth

Truth: halo `corpus/tools/requests-axios.mjs` (368 rows), thingsboard `corpus/tools/requests-angular.mjs` (695 rows).

| app | group | shape | count | reason |
|---|---|---|---|---|
| halo | request | call site in a `.vue` single-file component | 286 | Vue is not read (design B6); the truth lists these sites, so each scores as a miss. |
| halo | request | call of a core extension operation (`/apis/<group>/v1alpha1/<plural>[/{name}]`, legacy `/api/v1alpha1/...`) | 40 | The request is read exactly (row equals the truth) but no Java route exists to join: the routes of these resources are made at run time from `@GVK` extension classes. |
| halo | request | `coreApiClient` imported by a workspace package whose folder has no tsconfig `paths` entry for it | 1 | A bare specifier naming a workspace package is not resolved without a `paths` entry. |
| halo | request | client held in a variable (`const c = coreApiClient.x; c.op()`) | not counted | The extractor follows only the chain written at the call. |
| thingsboard | request | call through an app wrapper (`this.streamEvents(url)`, `resourcesService.downloadResource(url)`, `this.http.get(` built by a helper, a `query` variable) | 13 extra | The truth reads only direct `this.http.<verb>` sites with a path it can evaluate; the index follows the wrapper and the helper's path. |
| thingsboard | request | url variable that is reassigned (`url = c ? a : b`, `url += segment`) | about 40 sites, not counted again | Each value the URL may hold at the call is a request of its own, four at most; a value that cannot be read gives none. |
| thingsboard | request | request segment `{x}` meeting a literal route segment | not counted | Never joined; a literal request segment may join a route variable (`/api/tenant/edgeInfos` joins `/api/tenant/{tenantId}`, as Spring would). |
| thingsboard | request | `/api/components/${t}&ruleChainType=${r}` (`&` for `?` in the app), `/api/tenant/edgeInfos${q}&type=` | 2 missed | The truth reads the first as one path variable and joins the second to the variable route `/api/tenant/{tenantId}`; arguable. The index drops a segment glued to `&`. |

| a local app | request | call through a hook that takes an options object (`hook({ url, ... })`) whose body binds `fetchFn = fetch` by default parameter and passes it on | about 160 | No public-framework name and no second corpus app shows the shape, so no general rule is written; a hook name in a rules table would fit one app. |
| a local app | request | `apiFetch(url, { method, headers })` inside a mutation callback, 2 sites with a literal path | 2 | Not classified further; the wrapper and the verb override read on the other sites. |

## Shapes that are not read

Correct code whose rows are missing or keep a wildcard; no wrong row is known for them.

| area | shape | what happens |
|---|---|---|
| URL values | an array pattern (`const [a] = X`), a `useFactory` provider, an object with a spread, `NAME.join('/')` in a route path constant | The value is unknown and counts as a base or a wildcard. |
| interceptors | the request is sent inside a callback (`switchMap(() => next(req.clone(...)))`), in a `try`, or tested by a helper of its own (`if (this.isAbsolute(req.url))`) | The interceptor cannot be read, so URLs stay as the code states them. |
| beans in tests | an injected field whose type also has a fake in the test sources | Each implementation is kept: which one runs depends on the test's configuration. |
| choices | a `switch` over a constant argument | Each arm's value is kept; only `? :` is narrowed by a known argument. |
| Spring Data | `@NamedEntityGraph` without a name, `@NamedSubgraph` | The paths of the graph are not counted as uses of the properties. |
| Lombok | `@Delegate`, `@Accessors(prefix = ...)`, `@Builder(buildMethodName = ...)` | The generated methods are not known, so calls of them have no row. |
| MapStruct | `@InheritInverseConfiguration` of a method whose mappings are themselves inherited | Only the mappings written on the named method are turned around. |
| Angular | `@HostBinding` and `@HostListener` on a member | No row for the member; the `host` object of the decorator is read. |
| Angular | `http.request(new HttpRequest(...))` | Shown as a path reference, not as a request. |
| Angular typing | `toSignal(x, { initialValue })`, CDK drag events, signal forms, NgRx `ComponentStore`, `signalMethod` and `entityConfig`, `debugElement.injector.get(X)` | The value has no type, so members read off it have no row. |
