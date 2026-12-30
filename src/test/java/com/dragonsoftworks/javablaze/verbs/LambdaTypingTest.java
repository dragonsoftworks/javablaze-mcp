package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.IntStream;

class LambdaTypingTest {

    private static Grammar project(Path root, String use) throws Exception {
        Fixtures.write(root, "p/Spec.java", "package p; public class Spec { void publish() {} }");
        Fixtures.write(root, "p/Other.java", "package p; public class Other { void publish() {} }");
        Fixtures.write(
                root,
                "p/Use.java",
                "package p; import java.util.*; import java.util.stream.*;\n" + use);
        return new Grammar(SourceIndex.build(root, 2));
    }

    @Test
    void collectionLambdaParamTakesTheDeclaredElementType(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  List<Spec> specs;\n"
                                + "  void a() { specs.forEach(s -> s.publish()); }\n"
                                + "}");
        assertTrue(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:4"));
        assertFalse(FlatRows.of(g.answer("used_by Other.publish")).contains("Use.java:4"));
    }

    @Test
    void mapLambdaParamsTakeKeyAndValueTypes(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  void a(Map<Other, Spec> m) {\n"
                                + "    m.forEach((k, v) -> { k.publish(); v.publish(); });\n"
                                + "  }\n"
                                + "}");
        assertTrue(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:4"));
        assertTrue(FlatRows.of(g.answer("used_by Other.publish")).contains("Use.java:4"));
    }

    @Test
    void optionalAndStreamLambdaParams(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  void a(Optional<Spec> o) { o.ifPresent(s -> s.publish()); }\n"
                                + "  void b(Stream<Other> t) { t.forEach(x -> x.publish()); }\n"
                                + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        assertTrue(spec.contains("Use.java:3") && !spec.contains("Use.java:4"));
        assertTrue(other.contains("Use.java:4") && !other.contains("Use.java:3"));
    }

    @Test
    void anArgumentThatNamesNoSourceTypeStaysSilent(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use<E> {\n"
                                + "  void a(List<E> es, List<String> ss) {\n"
                                + "    es.forEach(e -> e.publish());\n"
                                + "    ss.forEach(s -> s.publish());\n"
                                + "  }\n"
                                + "}");
        assertFalse(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:4"));
        assertFalse(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:5"));
    }

    @Test
    void methodReferenceOnATypeNameIsTyped(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                                + "  void a(List<Spec> l) { l.forEach(Spec::publish); }\n"
                                + "}");
        assertTrue(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java:3"));
        assertFalse(FlatRows.of(g.answer("used_by Other.publish")).contains("Use.java:3"));
    }

    @Test
    void publisherLambdaParamsTakeTheElementThroughTheChain(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Use {\n"
                            + "  Mono<Spec> find(String id) { return null; }\n"
                            + "  Flux<Other> all() { return null; }\n"
                            + "  void a() { find(\"a\").filter(x -> true).doOnNext(s ->"
                            + " s.publish()); }\n"
                            + "  void b() { all().map(o -> o).flatMap(o -> find(\"b\"))\n"
                            + "      .switchIfEmpty(null).map(s -> { s.publish(); return s; }); }\n"
                            + "  void c() { find(\"c\").flatMapMany(s -> all()).next()\n"
                            + "      .subscribe(o -> o.publish(), e -> e.publish()); }\n"
                            + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        assertTrue(spec.contains("Use.java:5") && spec.contains("Use.java:7"), spec);
        assertFalse(spec.contains("Use.java:9"), spec);
        assertTrue(other.contains("Use.java:9"), other);
        assertFalse(other.contains("x2") || other.contains("Use.java:5"), other);
        assertFalse(other.contains("Use.java:7"), other);
    }

    @Test
    void aReceiversTypeArgumentsReachItsMembers(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Holder<T> { T field; T value() { return field; }\n"
                                + "  void ifThere(java.util.function.Consumer<T> c) {} }\n"
                                + "class Base<T> { T first() { return null; } }\n"
                                + "class Middle<A, B> extends Base<B> {}\n"
                                + "class Specs extends Middle<Other, Spec> {}\n"
                                + "class Use {\n"
                                + "  Holder<Spec> held; Specs specs; Holder<Other> not;\n"
                                + "  void a() { held.value().publish(); }\n"
                                + "  void b() { held.field.publish(); }\n"
                                + "  void c() { held.ifThere(q -> q.publish()); }\n"
                                + "  void d() { specs.first().publish(); }\n"
                                + "  void e() { not.value().publish(); }\n"
                                + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        for (int line : new int[] {9, 10, 11, 12}) {
            assertTrue(spec.contains("Use.java:" + line + " "), line + ": " + spec);
            assertFalse(other.contains("Use.java:" + line + " "), other);
        }
        assertTrue(other.contains("Use.java:13 ") && !spec.contains("Use.java:13 "), other);
    }

    @Test
    void aSelfTypeKeepsTheTypeOfTheChain(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "class Node<S extends Node<S>> { S name() { return null; } }\n"
                            + "class Panel extends Node<Panel> { Panel pad() { return this; } }\n"
                            + "class Label extends Node<Label> { Label pad() { return this; } }\n"
                            + "class Use {\n"
                            + "  void a() { new Panel().name().pad(); }\n"
                            + "}");
        assertTrue(FlatRows.of(g.answer("used_by Panel.pad")).contains("Use.java:6"));
        assertFalse(FlatRows.of(g.answer("used_by Label.pad")).contains("Use.java:6"));
    }

    @Test
    void aLambdaTakesTheTypeOfThePlaceItIsWrittenFor(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "interface Seen<N> { void see(N n, int at); }\n"
                            + "class Box<T> { static <T> Box<T> of(Seen<T> s) { return null; } }\n"
                            + "class Use {\n"
                            + "  void a() { java.util.function.Function<Spec, Other> f =\n"
                            + "      s -> { s.publish(); return null; }; }\n"
                            + "  java.util.function.Consumer<Spec> b() {\n"
                            + "    return s -> s.publish(); }\n"
                            + "  Seen<Spec> field =\n"
                            + "      (s, i) -> s.publish();\n"
                            + "  Object c() {\n"
                            + "    return (java.util.function.Consumer<Spec>) s -> s.publish(); }\n"
                            + "  void d() {\n"
                            + "    field = (s, i) -> s.publish(); }\n"
                            + "  Box<Spec> e() {\n"
                            + "    return Box.of((s, i) -> s.publish()); }\n"
                            + "  java.util.function.Consumer<Spec> f() {\n"
                            + "    Runnable r = () -> { return; };\n"
                            + "    var o = new Object() { Object g() {\n"
                            + "      return x -> x.publish(); } };\n"
                            + "    return null; }\n"
                            + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        for (int line : new int[] {6, 8, 10, 12, 14, 16}) {
            assertTrue(spec.contains("Use.java:" + line + " "), line + ": " + spec);
            assertFalse(other.contains("Use.java:" + line + " "), other);
        }
        assertFalse(spec.contains("Use.java:20 "), spec);
    }

    @Test
    void argumentsThatWaitForEachOtherTellNoType(@TempDir Path root) throws Exception {
        Grammar g =
                project(
                        root,
                        "interface Seen<N> { N see(N n); }\n"
                            + "class Use {\n"
                            + "  static <T> List<T> of(Seen<T> s) { return null; }\n"
                            + "  static <X> void both(List<X> a, List<X> b) {}\n"
                            + "  void a() { var l = of(x -> { x.publish(); return x; }); }\n"
                            + "  void b() { both(of(x -> x.publish()), of(y -> y.publish())); }\n"
                            + "}");
        assertFalse(FlatRows.of(g.answer("used_by Spec.publish")).contains("Use.java"));
    }

    @Test
    void comparatorsAndCollectorsKeepTheElementType(@TempDir Path root) throws Exception {
        Fixtures.write(root, "p/Lot.java", "package p; class Lot { Spec spec() { return null; } }");
        String[] calls = {
            "all.stream().sorted(Comparator.comparing(s -> s.publish()));",
            "all.sort(Comparator.comparingInt(s -> s.publish()));",
            "all.stream().collect(Collectors.groupingBy(s -> s.publish()));",
            "all.stream().collect(Collectors.toMap(s -> s.publish(), s -> 1));",
            "all.stream().collect(toMap(s -> 1, s -> s.publish()));",
            "Comparator<Spec> c = Comparator.comparing(s -> s.publish());",
            "lots.stream().collect(Collectors.mapping(l -> l.spec(),"
                    + " Collectors.partitioningBy(s -> s.publish())));",
            "var l = all.stream().collect(Collectors.toList()); l.get(0).publish();",
            "var m = all.stream().collect(Collectors.groupingBy(s -> 1));"
                    + " m.get(1).get(0).publish();",
            "var m = lots.stream().collect(Collectors.toMap(l -> l.spec(), l -> 1));"
                    + " m.keySet().forEach(s -> s.publish());",
            "var m = all.stream().collect(toMap(s -> 1, Function.identity()));"
                    + " m.get(1).publish();",
            "var t = all.stream().collect(Collectors.toCollection(TreeSet::new));"
                    + " t.first().publish();",
        };
        StringBuilder use = new StringBuilder("import java.util.function.*;\n");
        use.append("import static java.util.stream.Collectors.toMap;\n");
        use.append("class Use { List<Spec> all; List<Lot> lots;\n");
        for (int i = 0; i < calls.length; i++) {
            use.append("  void a" + i + "() { " + calls[i] + " }\n");
        }
        Grammar g = project(root, use + "}");
        String spec = FlatRows.of(g.answer("used_by Spec.publish"));
        String other = FlatRows.of(g.answer("used_by Other.publish"));
        for (int i = 0; i < calls.length; i++) {
            assertTrue(spec.contains("Use.a" + i + "()"), calls[i] + "\n" + spec);
            assertFalse(other.contains("Use.a" + i + "()"), calls[i] + "\n" + other);
        }
    }

    /** One call of the JDK a line: each hands a Line on to {@code t()}. */
    private static final String JDK_CALLS =
            """
                os.stream().flatMap(o -> o.ls().stream()).reduce((a, b) -> a).get().t();
                os.stream().map(Ord::ls).flatMap(List::stream).forEach(l -> l.t());
                os.stream().map(Ord::ls).flatMap(Collection::stream).forEach(Line::t);
                f.thenApply(o -> o.ls()).thenAccept(ls -> ls.forEach(l -> l.t()));
                f.thenApply(Ord::line).thenAccept(l -> l.t());
                f.thenCompose(o -> CompletableFuture.supplyAsync(() -> o.line())).join().t();
                CompletableFuture.supplyAsync(() -> o.line()).thenAccept(l -> l.t());
                f.whenComplete((o2, e) -> o2.line().t());
                f.handle((o2, e) -> o2.line()).join().t();
                fn.apply(o).t();
                fn.andThen(l -> { l.t(); return 1; });
                Arrays.asList(o.line()).get(0).t();
                Arrays.asList(o.line()).forEach(l -> l.t());
                Collections.unmodifiableList(o.ls()).get(0).t();
                Collections.max(o.ls(), null).t();
                Collections.emptyList(); new ArrayList<>(o.ls()).get(0).t();
                new ArrayList<>(o.ls()).forEach(l -> l.t());
                new HashSet<>(o.ls()).stream().forEach(l -> l.t());
                o.ls().iterator().next().t();
                o.ls().listIterator().next().t();
                o.ls().stream().toArray(Line[]::new)[0].t();
                Map.of("a", o.line()).get("a").t();
                Map.entry("a", o.line()).getValue().t();
                tm.firstEntry().getValue().t();
                tm.headMap("a").values().iterator().next().t();
                tm.entrySet().stream().sorted(Map.Entry.comparingByKey()).map(e -> \
            e.getValue()).forEach(l -> l.t());
                tm.entrySet().stream().max(Map.Entry.comparingByValue(Comparator.comparing(l -> \
            l.t()))).get();
                tm.merge("a", o.line(), (a, b) -> { a.t(); return b; });
                tm.compute("a", (k, v) -> v).t();
                tm.computeIfAbsent("a", k -> o.line()).t();
                Stream.of(o.line(), o.line()).forEach(l -> l.t());
                Stream.concat(o.ls().stream(), o.ls().stream()).forEach(l -> l.t());
                Stream.generate(() -> o.line()).findFirst().get().t();
                Stream.iterate(o.line(), l -> l).findFirst().get().t();
                IntStream.range(0, 3).mapToObj(i -> o.line()).forEach(l -> l.t());
                o.ls().stream().collect(Collectors.toCollection(ArrayList::new)).get(0).t();
                o.ls().stream().toList().getFirst().t();
                Optional.of(o).map(Ord::line).orElseGet(null).t();
                Optional.of(o).flatMap(x -> Optional.of(x.line())).stream().forEach(l -> l.t());
                Optional.ofNullable(o.line()).or(() -> Optional.empty()).get().t();
                Objects.requireNonNullElseGet(o.line(), () -> null).t();
                q.poll().t();
                pq.peek().t();
                dq.peekLast().t();
                cow.get(0).t();
                chm.values().stream().findFirst().get().t();
                ref.get().t();
                ref.updateAndGet(l -> { l.t(); return l; });
                ex.submit(() -> o.line()).get().t();
                ex.invokeAll(new ArrayList<Callable<Line>>()).get(0).get().t();
                sup.get().t();
                bf.apply(o, 1).t();
                uo.apply(o.line()).t();
                tl.get().t();
                o.ls().stream().mapMulti((l, s) -> l.t());
                o.ls().stream().reduce(o.line(), (a, b) -> b).t();
                o.ls().toArray(new Line[0])[0].t();
                o.ls().stream().collect(Collectors.toMap(l -> 1, Function.identity())).get(1).t();
                o.ls().stream().collect(Collectors.groupingBy(l -> 1, TreeMap::new, \
            Collectors.toList())).firstEntry().getValue().get(0).t();
                o.ls().stream().collect(Collectors.teeing(Collectors.toList(), \
            Collectors.counting(), (a, b) -> a)).get(0).t();
                List.copyOf(o.ls()).get(0).t();
                Set.copyOf(o.ls()).iterator().next().t();
                o.ls().stream().sorted(Comparator.comparing((Line l) -> 1).thenComparing(l -> \
            l.t()));
                o.ls().stream().sorted(Collections.reverseOrder(Comparator.comparing(l -> l.t())));
                o.ls().reversed().get(0).t();
                o.ls().stream().map(l -> Map.entry(l, 1)).forEach(e -> e.getKey().t());
                it.forEachRemaining(l -> l.t());
                o.ls().spliterator().tryAdvance(l -> l.t());
                StreamSupport.stream(o.ls().spliterator(), false).forEach(l -> l.t());
                wr.get().t();
                Arrays.stream(arr).map(l -> l).forEach(l -> l.t());
                Stream.of(arr).forEach(l -> l.t());
                List.of(arr).get(0).t();
                arr.clone()[0].t();
                new Thread(() -> o.line().t()).start();
                new HashMap<>(tm).get("a").t();
                Optional.of(o.ls()).orElse(List.of()).get(0).t();
                Optional.of(o.ls()).orElseGet(ArrayList::new).get(0).t();
                (o.ls() == null ? List.<Line>of() : o.ls()).get(0).t();
            """;

    @Test
    void callsOfTheJdkKeepTheirTypes(@TempDir Path root) throws Exception {
        String members =
                """
                import java.lang.ref.*; import java.util.concurrent.*;
                import java.util.concurrent.atomic.*; import java.util.function.*;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Ord { List<Line> ls() { return null; } Line line() { return null; } }
                class Use {
                  Ord o; List<Ord> os; CompletableFuture<Ord> f; Function<Ord, Line> fn;
                  TreeMap<String, Line> tm; Queue<Line> q; PriorityQueue<Line> pq; Deque<Line> dq;
                  CopyOnWriteArrayList<Line> cow; ConcurrentHashMap<String, Line> chm;
                  AtomicReference<Line> ref; ExecutorService ex; Supplier<Line> sup;
                  BiFunction<Ord, Integer, Line> bf; UnaryOperator<Line> uo; ThreadLocal<Line> tl;
                  Iterator<Line> it; WeakReference<Line> wr; Line[] arr;
                """;
        assertEquals(List.of(), untyped(root, members, JDK_CALLS));
    }

    private static final String SPRING_CALLS =
            """
            m.map(Ord::line).subscribe(l -> l.t());
            m.zipWith(ml).map(z -> z.getT2()).subscribe(l -> l.t());
            m.map(o -> o.ls()).flatMapIterable(ls -> ls).next().block().t();
            m.flatMap(o -> Mono.just(o.line())).thenReturn(1); ml.toFuture().join().t();
            m.then(ml).block().t();
            fl.collectList().subscribe(ls -> ls.get(0).t());
            fl.reduce((a, b) -> { a.t(); return b; });
            Mono.fromCallable(() -> o.line()).block().t();
            Flux.fromIterable(o.ls()).blockFirst().t();
            Mono.zip(m, ml).map(z -> z.getT2().t());
            ml.onErrorResume(e -> Mono.empty()).block().t();
            page.map(o -> o.line()).getContent().get(0).t();
            page.stream().map(Ord::line).forEach(l -> l.t());
            for (Ord x : page) { x.line().t(); }
            slice.map(o -> o.line()).forEach(l -> l.t());
            ResponseEntity.ok(o.line()).getBody().t();
            ResponseEntity.status(200).body(o.line()).getBody().t();
            new ResponseEntity<>(o.line(), null).getBody().t();
            beans.getIfAvailable(() -> null).t();
            beans.ifAvailable(l -> l.t());
            beans.orderedStream().forEach(l -> l.t());
            ArgumentCaptor.forClass(Line.class).getAllValues().forEach(l -> l.t());
            captor.getAllValues().get(0).t();
            """;

    @Test
    void callsOfSpringAndReactorKeepTheirTypes(@TempDir Path root) throws Exception {
        String members =
                """
                import org.mockito.ArgumentCaptor; import org.springframework.beans.factory.*;
                import org.springframework.data.domain.*; import org.springframework.http.*;
                import reactor.core.publisher.*;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Ord { List<Line> ls() { return null; } Line line() { return null; } }
                class Use {
                  Ord o; Mono<Ord> m; Mono<Line> ml; Flux<Line> fl; Page<Ord> page; Slice<Ord> slice;
                  ObjectProvider<Line> beans; ArgumentCaptor<Line> captor;
                """;
        assertEquals(List.of(), untyped(root, members, SPRING_CALLS));
    }

    @Test
    void aTypeOfTheProjectOrAnotherLibraryIsNoneOfReactor(@TempDir Path root) throws Exception {
        String members =
                """
                import other.lib.Mono;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Use {
                  Mono<Line> m;
                """;
        assertEquals(List.of("m.block().t();"), untyped(root, members, "m.block().t();"));
    }

    private static final String CLASS_CALLS =
            """
            rt.getForObject("/l", Line.class).t();
            rt.getForObject("/l/{id}", Line.class, 7).t();
            rt.postForObject("/l", o, Line.class).t();
            rt.getForEntity("/l", Line.class).getBody().t();
            rt.postForEntity("/l", o, Line.class).getBody().t();
            rt.exchange("/l", HttpMethod.GET, null, Line.class).getBody().t();
            rest.get().uri("/l").retrieve().body(Line.class).t();
            rest.post().uri("/l").contentType(null).body(o).retrieve().toEntity(Line.class).getBody().t();
            rest.get().uri("/l").retrieve().body(new ParameterizedTypeReference<List<Line>>() {}).get(0).t();
            web.get().uri("/l").retrieve().bodyToMono(Line.class).block().t();
            web.get().uri("/l").retrieve().bodyToFlux(Line.class).subscribe(l -> l.t());
            web.post().uri("/l").bodyValue(o).retrieve().toEntity(Line.class).block().getBody().t();
            json.readValue("{}", Line.class).t();
            json.convertValue(o, Line.class).t();
            json.readValue("[]", new TypeReference<List<Line>>() {}).get(0).t();
            tools.readValue("{}", Line.class).t();
            em.find(Line.class, 1L).t();
            em.getReference(Line.class, 1L).t();
            context.getBean(Line.class).t();
            context.getBean("line", Line.class).t();
                context.getBean(Line.class, "x").t();
            mock(Line.class).t();
            Mockito.mock(Line.class).t();
            """;

    @Test
    void aLibraryCallHandedAClassGivesBackOne(@TempDir Path root) throws Exception {
        String members =
                """
                import static org.mockito.Mockito.mock; import org.mockito.Mockito;
                import org.springframework.context.ApplicationContext;
                import org.springframework.core.ParameterizedTypeReference;
                import org.springframework.http.*; import org.springframework.web.client.*;
                import org.springframework.web.reactive.function.client.WebClient;
                import com.fasterxml.jackson.core.type.TypeReference;
                import com.fasterxml.jackson.databind.ObjectMapper;
                import jakarta.persistence.EntityManager; import tools.jackson.databind.json.JsonMapper;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Ord {}
                class Use {
                  Ord o; RestTemplate rt; RestClient rest; WebClient web; ObjectMapper json;
                  JsonMapper tools; EntityManager em; ApplicationContext context;
                """;
        assertEquals(List.of(), untyped(root, members, CLASS_CALLS));
        String named = "class Lines extends TypeReference<List<Line>> {}\nclass Use {";
        assertEquals(
                List.of(),
                untyped(
                        root,
                        members.replace("class Use {", named),
                        "json.readValue(\"[]\", new Lines()).get(0).t();"));
    }

    private static final String REPOSITORY_CALLS =
            """
            rs.findById(1L).orElseThrow().t();
            rs.findById(1L).map(l -> l.t());
            rs.save(new Line()).t();
            rs.save(unknown()).t();
            rs.saveAll(made).get(0).t();
            rs.findAll().getFirst().t();
            rs.findAll(Sort.by("t")).get(0).t();
            rs.findAll(PageRequest.of(0, 1)).getContent().get(0).t();
            rs.findAll(Example.of(new Line())).get(0).t();
            rs.findOne(Example.of(new Line())).orElseThrow().t();
            rs.findBy(Example.of(new Line()), q -> q.first()).orElseThrow().t();
            Objects.requireNonNull(rs.saveAndFlush(made.get(0)).t());
            rs.getReferenceById(1L).t();
            specs.findAll(spec).get(0).t();
            specs.findAll(spec, PageRequest.of(0, 1)).forEach(l -> l.t());
            mine.findById(1L).orElseThrow().t();
            based.findAll().forEach(l -> l.t());
            based.findFirst().t();
            crud.findAll().forEach(l -> l.t());
            for (Line l : paged.findAll(Sort.unsorted())) { l.t(); }
            mongo.insert(new Line()).t();
            reactive.findById(1L).block().t();
            reactive.save(new Line()).map(l -> l.t());
            docs.findAll().blockFirst().t();
            """;

    @Test
    void callsOfSpringDataRepositoriesKeepTheirTypes(@TempDir Path root) throws Exception {
        String members =
                """
                import java.util.*; import org.springframework.data.domain.*;
                import org.springframework.data.jpa.domain.Specification;
                import org.springframework.data.jpa.repository.*;
                import org.springframework.data.repository.*;
                import org.springframework.data.repository.reactive.ReactiveCrudRepository;
                import org.springframework.data.mongodb.repository.*;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Ord {}
                interface Rs extends JpaRepository<Line, Long> {}
                interface Specs extends JpaRepository<Line, Long>, JpaSpecificationExecutor<Line> {}
                interface Mine extends JpaRepository<Ord, Long> { Optional<Line> findById(Long id); }
                interface Base<E> extends JpaRepository<E, Long> { default E findFirst() { return null; } }
                interface Based extends Base<Line> {}
                interface Crud extends CrudRepository<Line, Long> {}
                interface Paged extends PagingAndSortingRepository<Line, Long> {}
                interface Mongo extends MongoRepository<Line, Long> {}
                interface Reactive extends ReactiveCrudRepository<Line, Long> {}
                interface Docs extends ReactiveMongoRepository<Line, Long> {}
                class Use {
                  Rs rs; Specs specs; Mine mine; Based based; Crud crud; Paged paged; Mongo mongo;
                  Reactive reactive; Docs docs; List<Line> made; Specification<Line> spec;
                """;
        assertEquals(List.of(), untyped(root, members, REPOSITORY_CALLS));
        String calls = new Grammar(SourceIndex.build(root, 2)).answer("calls Use.c0");
        assertTrue(calls.contains("Line.t") && !calls.contains("Noise.t"), calls);
    }

    private static final String ASSERTJ_CALLS =
            """
            assertThat(o.line()).satisfies(l -> l.t());
            assertThat(o.line()).isNotNull().extracting(l -> l.t());
            assertThat(o.ls()).singleElement().satisfies(l -> assertThat(l.t()).isEqualTo(1));
            assertThat(o.ls()).hasSize(1).first().satisfies(l -> l.t());
            assertThat(o.ls()).as("x").last().matches(l -> l.t() > 0);
            assertThat(o.ls()).element(0).satisfies(l -> l.t());
            assertThat(o.ls()).allSatisfy(l -> l.t()).anySatisfy(l -> l.t());
            assertThat(o.ls()).allMatch(l -> l.t() > 0);
            assertThat(o.ls()).filteredOn(l -> l.t() > 0).isNotEmpty();
            assertThat(o.ls()).extracting(l -> l.t());
            assertThat(o.ls()).satisfiesExactly(l -> l.t(), m -> m.t());
            assertThat(many).singleElement().satisfies(l -> l.t());
            assertThat(many.stream()).first().satisfies(l -> l.t());
            assertThat(one).isPresent().get().satisfies(l -> l.t());
            assertThat(one).hasValueSatisfying(l -> l.t());
            assertThat(map).isNotNull().allSatisfy((k, v) -> v.t());
            assertThat(map).hasEntrySatisfying("a", v -> v.t());
            assertThat(o).extracting(Ord::line).satisfies(l -> l.t());
            assertThat(o.ls()).extracting(x -> x).first().satisfies(l -> l.t());
            Assertions.assertThat(o.ls()).first().satisfies(l -> l.t());
            assertThat(raw).asInstanceOf(type(Line.class)).satisfies(l -> l.t());
            assertThat(raw).asInstanceOf(InstanceOfAssertFactories.list(Line.class)).first().satisfies(l -> l.t());
            assertThat(raw).isInstanceOfSatisfying(Line.class, l -> l.t());
            assertThatThrownBy(() -> o.line()).isInstanceOfSatisfying(Line.class, l -> l.t());
            assertThatThrownBy(() -> o.line()).hasMessage("x").isInstanceOfSatisfying(Line.class, l -> l.t());
            assertThatExceptionOfType(Line.class).isThrownBy(() -> o.line()).satisfies(l -> l.t());
            assertThatExceptionOfType(Line.class).isThrownBy(() -> o.line()).withMessage("x").matches(l -> l.t() > 0);
            catchThrowableOfType(Line.class, () -> o.line()).t();
            catchThrowableOfType(() -> o.line(), Line.class).t();
            assertThat(o.ls()).extracting(l -> l.t(), l -> 1).containsExactly(tuple(1, 1));
            assertThat(o.line()).isNotEqualTo(null).isExactlyInstanceOf(Line.class).satisfies(l -> l.t());
            assertThat(o.line()).returns(1, l -> l.t());
            assertThat(o.ls()).isNotNull().doesNotContainNull().hasSizeGreaterThan(1).first().satisfies(l -> l.t());
            assertThat(o.ls()).withFailMessage("x").zipSatisfy(o.ls(), (l, m) -> l.t());
            assertThat(o.ls()).flatExtracting(l -> List.of(l.t()));
            """;

    @Test
    void assertionsOfAssertJKeepTheTypeOfWhatTheyAreHanded(@TempDir Path root) throws Exception {
        String members =
                """
                import static org.assertj.core.api.Assertions.*;
                import static org.assertj.core.api.InstanceOfAssertFactories.type;
                import org.assertj.core.api.*; import java.util.*;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Ord { List<Line> ls() { return null; } Line line() { return null; } }
                class Use {
                  Ord o; Set<Line> many; Optional<Line> one; Map<String, Line> map; Object raw;
                """;
        assertEquals(List.of(), untyped(root, members, ASSERTJ_CALLS));
        String calls = new Grammar(SourceIndex.build(root, 2)).answer("calls Use.c2");
        assertTrue(calls.contains("Line.t") && !calls.contains("Noise.t"), calls);
    }

    @Test
    void assertionsOfJUnitLeaveThoseOfAssertJTyped(@TempDir Path root) throws Exception {
        String members =
                """
                import static org.assertj.core.api.Assertions.*;
                import static org.junit.jupiter.api.Assertions.*;
                import static org.assertj.core.api.InstanceOfAssertFactories.type;
                import org.assertj.core.api.*; import java.util.*;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Ord { List<Line> ls() { return null; } Line line() { return null; } }
                class Use {
                  Ord o; Set<Line> many; Optional<Line> one; Map<String, Line> map; Object raw;
                """;
        assertEquals(List.of(), untyped(root, members, ASSERTJ_CALLS));
        String calls = new Grammar(SourceIndex.build(root, 2)).answer("calls Use.c2");
        assertTrue(calls.contains("Line.t") && !calls.contains("Noise.t"), calls);
    }

    private static final String PERSISTENCE_CALLS =
            """
            jdbc.queryForObject("q", Line.class).t();
            jdbc.queryForList("q", Line.class, 1).get(0).t();
            jdbc.query("q", (rs, i) -> new Line()).get(0).t();
            jdbc.query("q", new LineMapper(), 1).forEach(l -> l.t());
            jdbc.queryForObject("q", new LineMapper(), 1).t();
            jdbc.query("q", rs -> { return new Line(); }).t();
            named.query("q", Map.of(), new LineMapper()).get(0).t();
            named.queryForObject("q", Map.of(), Line.class).t();
            client.sql("q").param(1).query(Line.class).single().t();
            client.sql("q").param("a", 1).query(new LineMapper()).list().forEach(l -> l.t());
            client.sql("q").query(Line.class).optional().orElseThrow().t();
            tx.execute(status -> new Line()).t();
            em.merge(made).t();
            em.createQuery("q", Line.class).getResultList().get(0).t();
            em.createNamedQuery("q", Line.class).setParameter("a", 1).setMaxResults(1).getSingleResult().t();
            old.createQuery("q", Line.class).getResultStream().forEach(l -> l.t());
            """;

    @Test
    void callsOfJdbcTransactionsAndJpaKeepTheirTypes(@TempDir Path root) throws Exception {
        String members =
                """
                import java.util.*; import jakarta.persistence.EntityManager;
                import org.springframework.jdbc.core.*; import org.springframework.jdbc.core.namedparam.*;
                import org.springframework.jdbc.core.simple.JdbcClient;
                import org.springframework.transaction.support.TransactionTemplate;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class LineMapper implements RowMapper<Line> {
                  public Line mapRow(java.sql.ResultSet rs, int i) { return null; }
                }
                class Use {
                  JdbcTemplate jdbc; NamedParameterJdbcTemplate named; JdbcClient client;
                  TransactionTemplate tx; EntityManager em; javax.persistence.EntityManager old; Line made;
                """;
        assertEquals(List.of(), untyped(root, members, PERSISTENCE_CALLS));
        String calls = new Grammar(SourceIndex.build(root, 2)).answer("calls Use.c8");
        assertTrue(calls.contains("Line.t") && !calls.contains("Noise.t"), calls);
    }

    @Test
    void aTypeVariableInATypeArgumentIsItsBound(@TempDir Path root) throws Exception {
        String members =
                """
                import java.util.*; import java.util.function.*;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Use<E extends Line> {
                  List<E> many; Optional<E> one; Map<String, E> byKey;
                  Supplier<? extends E> made; E self;
                """;
        String calls =
                """
                many.get(0).t();
                many.forEach(e -> e.t());
                one.get().t();
                byKey.values().forEach(e -> e.t());
                made.get().t();
                self.t();
                """;
        assertEquals(List.of(), untyped(root, members, calls));
    }

    @Test
    void aTypeVariableOfAMethodInATypeArgumentIsItsBound(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Use.java",
                """
                package p; import java.util.*;
                class Line { int t() { return 1; } } class Noise { int t() { return 2; } }
                class Use { <T extends Line> void all(List<T> x) { x.forEach(l -> l.t()); } }
                """);
        String users = new Grammar(SourceIndex.build(root, 2)).answer("used_by Line.t");
        assertTrue(users.contains("Use.all"), users);
    }

    /**
     * The calls, each written in a method of its own, in which no use of {@code Line.t} is found.
     */
    private static List<String> untyped(Path root, String members, String lines) throws Exception {
        String[] calls = lines.split("\n");
        StringBuilder use = new StringBuilder(members);
        for (int i = 0; i < calls.length; i++) {
            use.append("  void c" + i + "() throws Exception { " + calls[i] + " }\n");
        }
        Grammar g = project(root, use + "}");
        String line = FlatRows.of(g.answer("used_by Line.t"));
        assertFalse(FlatRows.of(g.answer("used_by Noise.t")).contains("Use.c"));
        return IntStream.range(0, calls.length)
                .filter(i -> !line.contains("Use.c" + i + "()"))
                .mapToObj(i -> calls[i])
                .toList();
    }
}
