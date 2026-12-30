package com.dragonsoftworks.javablaze.rules;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The generic signatures of the types of Spring, Reactor, Jackson, JPA, AssertJ and Mockito that
 * hold or make a value of the project's types, written as their sources write them, less what tells
 * nothing of a type. The larger libraries have a file of their own beside this one.
 */
public final class LibrarySignatures {

    private LibrarySignatures() {}

    /** The JDK types the signatures name, in full names. */
    private static final Map<String, String> JDK =
            Stream.of(
                            "java.lang.Class java.lang.Iterable java.lang.Object java.lang.String",
                            "java.lang.Throwable java.util.Collection java.util.Comparator",
                            "java.util.Iterator java.util.List java.util.Map java.util.Optional"
                                    + " java.util.Set",
                            "java.util.concurrent.Callable java.util.concurrent.CompletableFuture",
                            "java.util.concurrent.CompletionStage java.util.function.BiConsumer",
                            "java.util.function.BiFunction java.util.function.BiPredicate",
                            "java.util.function.Consumer java.util.function.Function",
                            "java.util.function.Predicate java.util.function.Supplier",
                            "java.util.stream.Collector java.util.stream.Stream java.lang.Runnable",
                            "java.lang.Boolean java.lang.Long java.lang.Void java.time.Duration")
                    .flatMap(line -> Arrays.stream(line.split(" ")))
                    .collect(Collectors.toMap(LibrarySignatures::simple, Function.identity()));

    /** A type and its supertypes on one line, each of its members on a line below. */
    private static final String REACTOR =
            """
            org.reactivestreams.Publisher<T>

            reactor.util.function.Tuple2<A, B>
              A getT1()
              B getT2()

            reactor.util.function.Tuple3<A, B, C> : Tuple2<A, B>
              C getT3()

            reactor.core.publisher.Mono<T> : Publisher<T>
              static <E> Mono<E> just(E)
              static <E> Mono<E> justOrEmpty(E)
              static <E> Mono<E> justOrEmpty(Optional<E>)
              static <E> Mono<E> empty()
              static <E> Mono<E> error(Object)
              static <E> Mono<E> never()
              static <E> Mono<E> defer(Supplier<Mono<E>>)
              static <E> Mono<E> from(Publisher<E>)
              static <E> Mono<E> fromCallable(Callable<E>)
              static <E> Mono<E> fromSupplier(Supplier<E>)
              static <E> Mono<E> fromFuture(CompletableFuture<E>)
              static <E> Mono<E> fromFuture(Supplier<CompletableFuture<E>>)
              static <E> Mono<E> fromCompletionStage(CompletionStage<E>)
              static <A, B> Mono<Tuple2<A, B>> zip(Mono<A>, Mono<B>)
              static <A, B, C> Mono<Tuple3<A, B, C>> zip(Mono<A>, Mono<B>, Mono<C>)
              static <A, B, O> Mono<O> zip(Mono<A>, Mono<B>, BiFunction<A, B, O>)
              <R> Mono<R> map(Function<T, R>)
              <R> Mono<R> mapNotNull(Function<T, R>)
              <R> Mono<R> flatMap(Function<T, Mono<R>>)
              <R> Flux<R> flatMapMany(Function<T, Publisher<R>>)
              <R> Flux<R> flatMapIterable(Function<T, Iterable<R>>)
              <P> P as(Function<Mono<T>, P>)
              <V> Mono<V> transform(Function<Mono<T>, Publisher<V>>)
              <E> Mono<E> cast(Class<E>)
              <E> Mono<E> ofType(Class<E>)
              Mono<T> filter(Predicate<T>)
              Mono<T> filterWhen(Function<T, Publisher<Boolean>>)
              Mono<T> switchIfEmpty(Mono<T>)
              Mono<T> defaultIfEmpty(T)
              Mono<T> or(Mono<T>)
              Mono<T> doOnNext(Consumer<T>)
              Mono<T> doOnSuccess(Consumer<T>)
              Mono<T> doOnError(Consumer<Throwable>)
              <E> Mono<T> doOnError(Class<E>, Consumer<E>)
              Mono<T> doOnError(Predicate<Throwable>, Consumer<Throwable>)
              Mono<T> doOnSubscribe(Consumer<Subscription>)
              Mono<T> doOnCancel(Runnable)
              Mono<T> doOnTerminate(Runnable)
              Mono<T> doAfterTerminate(Runnable)
              Mono<T> doFirst(Runnable)
              Mono<T> doFinally(Consumer<SignalType>)
              Mono<T> delayUntil(Function<T, Publisher<?>>)
              Mono<T> delayElement(Duration)
              Mono<T> onErrorResume(Function<Throwable, Mono<T>>)
              <E> Mono<T> onErrorResume(Class<E>, Function<E, Mono<T>>)
              Mono<T> onErrorResume(Predicate<Throwable>, Function<Throwable, Mono<T>>)
              Mono<T> onErrorMap(Function<Throwable, Throwable>)
              <E> Mono<T> onErrorMap(Class<E>, Function<E, Throwable>)
              Mono<T> onErrorMap(Predicate<Throwable>, Function<Throwable, Throwable>)
              Mono<T> onErrorReturn(T)
              Mono<T> onErrorReturn(Object, T)
              Mono<T> onErrorComplete()
              Mono<T> onErrorComplete(Object)
              Mono<T> retry()
              Mono<T> retry(long)
              Mono<T> retryWhen(Retry)
              Mono<T> timeout(Duration)
              Mono<T> timeout(Duration, Object)
              Mono<T> timeout(Duration, Mono<T>, Scheduler)
              Mono<T> cache()
              Mono<T> cache(Duration)
              Mono<T> contextWrite(Object)
              Mono<T> subscribeOn(Scheduler)
              Mono<T> publishOn(Scheduler)
              Mono<T> checkpoint()
              Mono<T> checkpoint(String)
              Mono<T> checkpoint(String, boolean)
              Mono<T> log()
              Mono<T> log(String)
              Mono<T> log(String, Level, SignalType...)
              Mono<T> single()
              Mono<Boolean> hasElement()
              Flux<T> flux()
              Flux<T> repeat()
              Flux<T> repeat(Object)
              Mono<Void> then()
              <V> Mono<V> then(Mono<V>)
              <V> Mono<V> thenReturn(V)
              <V> Flux<V> thenMany(Publisher<V>)
              Mono<Void> and(Publisher<?>)
              <O> Mono<Tuple2<T, O>> zipWith(Mono<O>)
              <O, R> Mono<R> zipWith(Mono<O>, BiFunction<T, O, R>)
              <O> Mono<Tuple2<T, O>> zipWhen(Function<T, Mono<O>>)
              <O, R> Mono<R> zipWhen(Function<T, Mono<O>>, BiFunction<T, O, R>)
              T block()
              T block(Duration)
              Optional<T> blockOptional()
              Optional<T> blockOptional(Duration)
              CompletableFuture<T> toFuture()
              Disposable subscribe()
              Disposable subscribe(Consumer<T>)
              Disposable subscribe(Consumer<T>, Consumer<Throwable>)
              Disposable subscribe(Consumer<T>, Consumer<Throwable>, Runnable)

            reactor.core.publisher.Flux<T> : Publisher<T>
              static <E> Flux<E> just(E...)
              static <E> Flux<E> empty()
              static <E> Flux<E> error(Object)
              static <E> Flux<E> never()
              static <E> Flux<E> defer(Supplier<Publisher<E>>)
              static <E> Flux<E> from(Publisher<E>)
              static <E> Flux<E> fromIterable(Iterable<E>)
              static <E> Flux<E> fromStream(Stream<E>)
              static <E> Flux<E> fromStream(Supplier<Stream<E>>)
              static <E> Flux<E> fromArray(E[])
              static <E> Flux<E> concat(Publisher<E>...)
              static <E> Flux<E> merge(Publisher<E>...)
              static <A, B> Flux<Tuple2<A, B>> zip(Publisher<A>, Publisher<B>)
              <R> Flux<R> map(Function<T, R>)
              <R> Flux<R> mapNotNull(Function<T, R>)
              <R> Flux<R> flatMap(Function<T, Publisher<R>>)
              <R> Flux<R> flatMap(Function<T, Publisher<R>>, int)
              <R> Flux<R> concatMap(Function<T, Publisher<R>>)
              <R> Flux<R> concatMap(Function<T, Publisher<R>>, int)
              <R> Flux<R> flatMapSequential(Function<T, Publisher<R>>)
              <R> Flux<R> flatMapSequential(Function<T, Publisher<R>>, int)
              <R> Flux<R> switchMap(Function<T, Publisher<R>>)
              <R> Flux<R> flatMapIterable(Function<T, Iterable<R>>)
              <R> Flux<R> concatMapIterable(Function<T, Iterable<R>>)
              <P> P as(Function<Flux<T>, P>)
              <V> Flux<V> transform(Function<Flux<T>, Publisher<V>>)
              <E> Flux<E> cast(Class<E>)
              <E> Flux<E> ofType(Class<E>)
              Flux<T> filter(Predicate<T>)
              Flux<T> filterWhen(Function<T, Publisher<Boolean>>)
              Flux<T> switchIfEmpty(Publisher<T>)
              Flux<T> defaultIfEmpty(T)
              Flux<T> doOnNext(Consumer<T>)
              Flux<T> doOnError(Consumer<Throwable>)
              <E> Flux<T> doOnError(Class<E>, Consumer<E>)
              Flux<T> doOnError(Predicate<Throwable>, Consumer<Throwable>)
              Flux<T> doOnSubscribe(Consumer<Subscription>)
              Flux<T> doOnComplete(Runnable)
              Flux<T> doOnCancel(Runnable)
              Flux<T> doOnTerminate(Runnable)
              Flux<T> doAfterTerminate(Runnable)
              Flux<T> doFirst(Runnable)
              Flux<T> doFinally(Consumer<SignalType>)
              Flux<T> delayUntil(Function<T, Publisher<?>>)
              Flux<T> delayElements(Duration)
              Flux<T> onErrorResume(Function<Throwable, Publisher<T>>)
              <E> Flux<T> onErrorResume(Class<E>, Function<E, Publisher<T>>)
              Flux<T> onErrorResume(Predicate<Throwable>, Function<Throwable, Publisher<T>>)
              Flux<T> onErrorMap(Function<Throwable, Throwable>)
              <E> Flux<T> onErrorMap(Class<E>, Function<E, Throwable>)
              Flux<T> onErrorMap(Predicate<Throwable>, Function<Throwable, Throwable>)
              Flux<T> onErrorReturn(T)
              Flux<T> onErrorReturn(Object, T)
              Flux<T> onErrorContinue(BiConsumer<Throwable, Object>)
              Flux<T> retry()
              Flux<T> retry(long)
              Flux<T> retryWhen(Retry)
              Flux<T> timeout(Duration)
              Flux<T> timeout(Duration, Publisher<T>)
              Flux<T> cache()
              Flux<T> cache(Object)
              Flux<T> contextWrite(Object)
              Flux<T> subscribeOn(Scheduler)
              Flux<T> subscribeOn(Scheduler, boolean)
              Flux<T> publishOn(Scheduler)
              Flux<T> publishOn(Scheduler, int)
              Flux<T> checkpoint()
              Flux<T> checkpoint(String)
              Flux<T> checkpoint(String, boolean)
              Flux<T> log()
              Flux<T> log(String)
              Flux<T> log(String, Level, SignalType...)
              Flux<T> distinct()
              <V> Flux<T> distinct(Function<T, V>)
              Flux<T> distinctUntilChanged()
              Flux<T> sort()
              Flux<T> sort(Comparator<T>)
              Flux<T> take(Object)
              Flux<T> take(long, boolean)
              Flux<T> takeLast(int)
              Flux<T> takeWhile(Predicate<T>)
              Flux<T> takeUntil(Predicate<T>)
              Flux<T> skip(Object)
              Flux<T> skipWhile(Predicate<T>)
              Flux<T> skipUntil(Predicate<T>)
              Flux<T> repeat()
              Flux<T> repeat(Object)
              Flux<T> share()
              Flux<T> concatWith(Publisher<T>)
              Flux<T> concatWithValues(T...)
              Flux<T> mergeWith(Publisher<T>)
              Flux<T> startWith(Object...)
              Flux<List<T>> buffer()
              Flux<List<T>> buffer(Object)
              <O> Flux<Tuple2<T, O>> zipWith(Publisher<O>)
              <O, R> Flux<R> zipWith(Publisher<O>, BiFunction<T, O, R>)
              Mono<T> next()
              Mono<T> last()
              Mono<T> last(T)
              Mono<T> single()
              Mono<T> single(T)
              Mono<T> singleOrEmpty()
              Mono<T> elementAt(int)
              Mono<T> elementAt(int, T)
              Mono<T> reduce(BiFunction<T, T, T>)
              <R> Mono<R> reduce(R, BiFunction<R, T, R>)
              <R> Mono<R> collect(Collector<T, ?, R>)
              <R> Mono<R> collect(Supplier<R>, BiConsumer<R, T>)
              Mono<List<T>> collectList()
              Mono<List<T>> collectSortedList()
              Mono<List<T>> collectSortedList(Comparator<T>)
              <K> Mono<Map<K, T>> collectMap(Function<T, K>)
              <K, V> Mono<Map<K, V>> collectMap(Function<T, K>, Function<T, V>)
              <K> Mono<Map<K, Collection<T>>> collectMultimap(Function<T, K>)
              Mono<Boolean> any(Predicate<T>)
              Mono<Boolean> all(Predicate<T>)
              Mono<Boolean> hasElements()
              Mono<Long> count()
              Mono<Void> then()
              <V> Mono<V> then(Mono<V>)
              <V> Flux<V> thenMany(Publisher<V>)
              T blockFirst()
              T blockFirst(Duration)
              T blockLast()
              T blockLast(Duration)
              Stream<T> toStream()
              Stream<T> toStream(int)
              Iterable<T> toIterable()
              Disposable subscribe()
              Disposable subscribe(Consumer<T>)
              Disposable subscribe(Consumer<T>, Consumer<Throwable>)
              Disposable subscribe(Consumer<T>, Consumer<Throwable>, Runnable)
            """;

    private static final String SPRING =
            """
            org.springframework.data.util.Streamable<T> : Iterable<T>
              <R> Streamable<R> map(Function<T, R>)
              Streamable<T> filter(Predicate<T>)
              Stream<T> stream()
              List<T> toList()

            org.springframework.data.domain.Slice<T> : Streamable<T>
              <R> Slice<R> map(Function<T, R>)
              List<T> getContent()

            org.springframework.data.domain.Page<T> : Slice<T>
              static <E> Page<E> empty()
              static <E> Page<E> empty(Pageable)
              <R> Page<R> map(Function<T, R>)

            org.springframework.http.HttpEntity<T>
              void <init>(T)
              void <init>(T, Object)
              T getBody()

            org.springframework.http.ResponseEntity<T> : HttpEntity<T>
              void <init>(HttpStatusCode)
              void <init>(T, HttpStatusCode)
              void <init>(T, Object, HttpStatusCode)
              static <E> ResponseEntity<E> ok(E)
              static <E> ResponseEntity<E> of(Optional<E>)
              static <E> ResponseEntity<E> ofNullable(E)
              static ResponseEntity.BodyBuilder ok()
              static ResponseEntity.BodyBuilder status(Object)
              static ResponseEntity.BodyBuilder created(URI)
              static ResponseEntity.BodyBuilder accepted()
              static ResponseEntity.BodyBuilder badRequest()
              static ResponseEntity.BodyBuilder internalServerError()

            org.springframework.http.ResponseEntity.BodyBuilder
              ResponseEntity.BodyBuilder contentType(MediaType)
              ResponseEntity.BodyBuilder contentLength(long)
              ResponseEntity.BodyBuilder header(String, String...)
              ResponseEntity.BodyBuilder headers(Object)
              ResponseEntity.BodyBuilder cacheControl(CacheControl)
              ResponseEntity.BodyBuilder eTag(String)
              ResponseEntity.BodyBuilder location(URI)
              <E> ResponseEntity<E> body(E)
              <E> ResponseEntity<E> build()

            org.springframework.beans.factory.ObjectFactory<T>
              abstract T getObject()

            org.springframework.beans.factory.ObjectProvider<T> : ObjectFactory<T>, Iterable<T>
              T getObject(Object...)
              T getIfAvailable()
              T getIfAvailable(Supplier<T>)
              T getIfUnique()
              T getIfUnique(Supplier<T>)
              void ifAvailable(Consumer<T>)
              void ifUnique(Consumer<T>)
              Stream<T> stream()
              Stream<T> orderedStream()

            org.mockito.ArgumentCaptor<T>
              static <E> ArgumentCaptor<E> forClass(Class<E>)
              static <E> ArgumentCaptor<E> captor(E...)
              T capture()
              T getValue()
              List<T> getAllValues()
            """;

    /** The calls that are handed a class, or a reference to a generic type, and give back one. */
    private static final String CLIENTS =
            """
            org.springframework.core.ParameterizedTypeReference<T>

            org.springframework.web.client.RestOperations
              <E> E getForObject(Object, Class<E>, Object...)
              <E> E postForObject(Object, Object, Class<E>, Object...)
              <E> E patchForObject(Object, Object, Class<E>, Object...)
              <E> ResponseEntity<E> getForEntity(Object, Class<E>, Object...)
              <E> ResponseEntity<E> postForEntity(Object, Object, Class<E>, Object...)
              <E> ResponseEntity<E> exchange(Object, HttpMethod, Object, Class<E>, Object...)
              <E> ResponseEntity<E> exchange(Object, Class<E>)
              <E> ResponseEntity<E> exchange(Object, HttpMethod, Object, ParameterizedTypeReference<E>, Object...)
              <E> ResponseEntity<E> exchange(Object, ParameterizedTypeReference<E>)

            org.springframework.web.client.RestTemplate : RestOperations

            org.springframework.web.client.RestClient
              RestClient.RequestHeadersUriSpec get()
              RestClient.RequestHeadersUriSpec head()
              RestClient.RequestHeadersUriSpec options()
              RestClient.RequestHeadersUriSpec delete()
              RestClient.RequestBodyUriSpec post()
              RestClient.RequestBodyUriSpec put()
              RestClient.RequestBodyUriSpec patch()
              RestClient.RequestBodyUriSpec method(HttpMethod)

            org.springframework.web.client.RestClient.RequestHeadersUriSpec : RestClient.RequestHeadersSpec
              RestClient.RequestHeadersSpec uri(Object, Object...)

            org.springframework.web.client.RestClient.RequestBodyUriSpec : RestClient.RequestBodySpec
              RestClient.RequestBodySpec uri(Object, Object...)

            org.springframework.web.client.RestClient.RequestHeadersSpec
              RestClient.RequestHeadersSpec accept(MediaType...)
              RestClient.RequestHeadersSpec header(String, String...)
              RestClient.RequestHeadersSpec headers(Consumer<HttpHeaders>)
              RestClient.RequestHeadersSpec attribute(String, Object)
              RestClient.RequestHeadersSpec cookie(String, String)
              RestClient.ResponseSpec retrieve()
              <E> E exchange(RestClient.RequestHeadersSpec.ExchangeFunction<E>)

            org.springframework.web.client.RestClient.RequestHeadersSpec.ExchangeFunction<T>
              abstract T exchange(HttpRequest, RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse)

            org.springframework.web.client.RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse
              <T> T bodyTo(Class<T>)
              <T> T bodyTo(ParameterizedTypeReference<T>)

            org.springframework.web.client.RestClient.RequestBodySpec : RestClient.RequestHeadersSpec
              RestClient.RequestBodySpec accept(MediaType...)
              RestClient.RequestBodySpec header(String, String...)
              RestClient.RequestBodySpec headers(Consumer<HttpHeaders>)
              RestClient.RequestBodySpec attribute(String, Object)
              RestClient.RequestBodySpec cookie(String, String)
              RestClient.RequestBodySpec contentType(MediaType)
              RestClient.RequestBodySpec contentLength(long)
              RestClient.RequestBodySpec body(Object)
              RestClient.RequestBodySpec body(Object, Object)

            org.springframework.web.client.RestClient.ResponseSpec
              RestClient.ResponseSpec onStatus(Object)
              RestClient.ResponseSpec onStatus(Object, Object)
              <E> E body(Class<E>)
              <E> ResponseEntity<E> toEntity(Class<E>)
              <E> E body(ParameterizedTypeReference<E>)
              <E> ResponseEntity<E> toEntity(ParameterizedTypeReference<E>)

            org.springframework.web.reactive.function.client.WebClient
              WebClient.RequestHeadersUriSpec get()
              WebClient.RequestHeadersUriSpec head()
              WebClient.RequestHeadersUriSpec options()
              WebClient.RequestHeadersUriSpec delete()
              WebClient.RequestBodyUriSpec post()
              WebClient.RequestBodyUriSpec put()
              WebClient.RequestBodyUriSpec patch()
              WebClient.RequestBodyUriSpec method(HttpMethod)

            org.springframework.web.reactive.function.client.WebClient.RequestHeadersUriSpec : WebClient.RequestHeadersSpec
              WebClient.RequestHeadersSpec uri(Object, Object...)

            org.springframework.web.reactive.function.client.WebClient.RequestBodyUriSpec : WebClient.RequestBodySpec
              WebClient.RequestBodySpec uri(Object, Object...)

            org.springframework.web.reactive.function.client.WebClient.RequestHeadersSpec
              WebClient.RequestHeadersSpec accept(MediaType...)
              WebClient.RequestHeadersSpec header(String, String...)
              WebClient.RequestHeadersSpec headers(Consumer<HttpHeaders>)
              WebClient.RequestHeadersSpec attribute(String, Object)
              WebClient.RequestHeadersSpec cookie(String, String)
              WebClient.ResponseSpec retrieve()
              <V> Mono<V> exchangeToMono(Function<ClientResponse, Mono<V>>)
              <V> Flux<V> exchangeToFlux(Function<ClientResponse, Flux<V>>)

            org.springframework.web.reactive.function.client.WebClient.RequestBodySpec : WebClient.RequestHeadersSpec
              WebClient.RequestBodySpec accept(MediaType...)
              WebClient.RequestBodySpec header(String, String...)
              WebClient.RequestBodySpec headers(Consumer<HttpHeaders>)
              WebClient.RequestBodySpec attribute(String, Object)
              WebClient.RequestBodySpec cookie(String, String)
              WebClient.RequestBodySpec contentType(MediaType)
              WebClient.RequestBodySpec contentLength(long)
              WebClient.RequestHeadersSpec bodyValue(Object)
              WebClient.RequestHeadersSpec body(Object)
              WebClient.RequestHeadersSpec body(Object, Object)

            org.springframework.web.reactive.function.client.ClientResponse
              <T> Mono<T> bodyToMono(Class<T>)
              <T> Flux<T> bodyToFlux(Class<T>)
              <T> Mono<T> bodyToMono(ParameterizedTypeReference<T>)
              <T> Flux<T> bodyToFlux(ParameterizedTypeReference<T>)
              <T> Mono<ResponseEntity<T>> toEntity(Class<T>)
              <T> Mono<ResponseEntity<List<T>>> toEntityList(Class<T>)
              <T> Mono<ResponseEntity<T>> toEntity(ParameterizedTypeReference<T>)
              <T> Mono<ResponseEntity<List<T>>> toEntityList(ParameterizedTypeReference<T>)

            org.springframework.web.reactive.function.client.WebClient.ResponseSpec
              WebClient.ResponseSpec onStatus(Object)
              WebClient.ResponseSpec onStatus(Object, Object)
              <E> Mono<E> bodyToMono(Class<E>)
              <E> Flux<E> bodyToFlux(Class<E>)
              <E> Mono<ResponseEntity<E>> toEntity(Class<E>)
              <E> Mono<ResponseEntity<List<E>>> toEntityList(Class<E>)
              <E> Mono<E> bodyToMono(ParameterizedTypeReference<E>)
              <E> Flux<E> bodyToFlux(ParameterizedTypeReference<E>)
              <E> Mono<ResponseEntity<E>> toEntity(ParameterizedTypeReference<E>)
              <E> Mono<ResponseEntity<List<E>>> toEntityList(ParameterizedTypeReference<E>)

            com.fasterxml.jackson.databind.ObjectMapper
              <E> E readValue(Object, Class<E>)
              <E> E readValue(Object, com.fasterxml.jackson.core.type.TypeReference<E>)
              <E> E readValue(Object, int, int, Class<E>)
              <E> E convertValue(Object, Class<E>)
              <E> E convertValue(Object, com.fasterxml.jackson.core.type.TypeReference<E>)
              <E> E treeToValue(Object, Class<E>)

            com.fasterxml.jackson.core.type.TypeReference<T>

            com.fasterxml.jackson.databind.json.JsonMapper : com.fasterxml.jackson.databind.ObjectMapper

            tools.jackson.databind.ObjectMapper
              <E> E readValue(Object, Class<E>)
              <E> E readValue(Object, tools.jackson.core.type.TypeReference<E>)
              <E> E readValue(Object, int, int, Class<E>)
              <E> E convertValue(Object, Class<E>)
              <E> E convertValue(Object, tools.jackson.core.type.TypeReference<E>)
              <E> E treeToValue(Object, Class<E>)

            tools.jackson.core.type.TypeReference<T>

            tools.jackson.databind.json.JsonMapper : tools.jackson.databind.ObjectMapper

            jakarta.persistence.EntityManager
              <E> E find(Class<E>, Object, Object...)
              <E> E getReference(Class<E>, Object)
              <E> E merge(E)
              jakarta.persistence.Query createQuery(String)
              <E> jakarta.persistence.TypedQuery<E> createQuery(String, Class<E>)
              <E> jakarta.persistence.TypedQuery<E> createQuery(jakarta.persistence.criteria.CriteriaQuery<E>)
              jakarta.persistence.Query createQuery(jakarta.persistence.criteria.CriteriaUpdate)
              jakarta.persistence.Query createQuery(jakarta.persistence.criteria.CriteriaDelete)
              <E> jakarta.persistence.TypedQuery<E> createNamedQuery(String, Class<E>)
              jakarta.persistence.criteria.CriteriaBuilder getCriteriaBuilder()

            javax.persistence.EntityManager
              <E> E find(Class<E>, Object, Object...)
              <E> E getReference(Class<E>, Object)
              <E> E merge(E)
              javax.persistence.Query createQuery(String)
              <E> javax.persistence.TypedQuery<E> createQuery(String, Class<E>)
              <E> javax.persistence.TypedQuery<E> createQuery(javax.persistence.criteria.CriteriaQuery<E>)
              javax.persistence.Query createQuery(javax.persistence.criteria.CriteriaUpdate)
              javax.persistence.Query createQuery(javax.persistence.criteria.CriteriaDelete)
              <E> javax.persistence.TypedQuery<E> createNamedQuery(String, Class<E>)
              javax.persistence.criteria.CriteriaBuilder getCriteriaBuilder()
            """;

    /** Each type's text by its full name. */
    private static final Map<String, String> TYPES =
            Stream.of(
                            REACTOR,
                            SPRING,
                            CLIENTS,
                            DataSignatures.REPOSITORIES,
                            AssertSignatures.ASSERTJ,
                            AssertSignatures.JUNIT,
                            PersistenceSignatures.JDBC,
                            DataMessagingSignatures.MESSAGING,
                            DataMessagingSignatures.REDIS,
                            DataMessagingSignatures.CACHE,
                            DataMessagingSignatures.MONGO)
                    .flatMap(text -> Arrays.stream(text.split("\n\n")))
                    .map(String::strip)
                    .collect(
                            Collectors.toMap(
                                    LibrarySignatures::declared,
                                    Function.identity(),
                                    (a, b) -> a,
                                    LinkedHashMap::new));

    /** The full name behind each name the signatures write. */
    private static final Map<String, String> FULL = fullNames();

    private static Map<String, String> fullNames() {
        Map<String, String> out = new LinkedHashMap<>(JDK);
        TYPES.keySet().forEach(name -> out.putIfAbsent(simple(name), name));
        return out;
    }

    private static String declared(String text) {
        return text.split("[<\\s]", 2)[0];
    }

    /** The name behind the package, a nested type's with the type around it. */
    private static String simple(String fullName) {
        return Arrays.stream(fullName.split("\\."))
                .filter(part -> Character.isUpperCase(part.charAt(0)))
                .collect(Collectors.joining("."));
    }

    public static boolean has(String fullName) {
        return TYPES.containsKey(fullName);
    }

    /** The line that declares the type, then one for each member. */
    public static List<String> of(String fullName) {
        return TYPES.get(fullName).lines().map(String::strip).toList();
    }

    /** The full name of a type the signatures name; the name itself for any other. */
    public static String fullName(String written) {
        return FULL.getOrDefault(written, written);
    }

    /** Whether a type of that simple name has signatures here. */
    public static boolean names(String simple) {
        return has(fullName(simple));
    }
}
