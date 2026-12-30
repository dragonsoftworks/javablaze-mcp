package com.dragonsoftworks.javablaze.rules;

/** The signatures of Spring Data's repositories and of the arguments that tell them apart. */
final class DataSignatures {

    private DataSignatures() {}

    static final String REPOSITORIES =
            """
            org.springframework.data.repository.Repository<T, ID>

            org.springframework.data.repository.CrudRepository<T, ID> : Repository<T, ID>
              <S extends T> S save(S)
              <S extends T> Iterable<S> saveAll(Iterable<S>)
              Optional<T> findById(ID)
              boolean existsById(ID)
              Iterable<T> findAll()
              Iterable<T> findAllById(Iterable<ID>)
              long count()

            org.springframework.data.repository.ListCrudRepository<T, ID> : CrudRepository<T, ID>
              <S extends T> List<S> saveAll(Iterable<S>)
              List<T> findAll()
              List<T> findAllById(Iterable<ID>)

            org.springframework.data.repository.PagingAndSortingRepository<T, ID> : Repository<T, ID>
              Iterable<T> findAll(Sort)
              Page<T> findAll(Pageable)

            org.springframework.data.repository.ListPagingAndSortingRepository<T, ID> : PagingAndSortingRepository<T, ID>
              List<T> findAll(Sort)

            org.springframework.data.repository.query.QueryByExampleExecutor<T>
              <S extends T> Optional<S> findOne(Example<S>)
              <S extends T> Iterable<S> findAll(Example<S>)
              <S extends T> Iterable<S> findAll(Example<S>, Sort)
              <S extends T> Page<S> findAll(Example<S>, Pageable)
              <S extends T, R> R findBy(Example<S>, Function<FluentQuery.FetchableFluentQuery<S>, R>)

            org.springframework.data.repository.query.ListQueryByExampleExecutor<T> : QueryByExampleExecutor<T>
              <S extends T> List<S> findAll(Example<S>)
              <S extends T> List<S> findAll(Example<S>, Sort)

            org.springframework.data.repository.query.FluentQuery.FetchableFluentQuery<T>
              FluentQuery.FetchableFluentQuery<T> sortBy(Sort)
              FluentQuery.FetchableFluentQuery<T> limit(int)
              <R> FluentQuery.FetchableFluentQuery<R> as(Class<R>)
              FluentQuery.FetchableFluentQuery<T> project(String...)
              Optional<T> one()
              T oneValue()
              Optional<T> first()
              T firstValue()
              List<T> all()
              Page<T> page(Pageable)
              Slice<T> slice(Pageable)
              Stream<T> stream()

            org.springframework.data.repository.query.FluentQuery.ReactiveFluentQuery<T>
              FluentQuery.ReactiveFluentQuery<T> sortBy(Sort)
              FluentQuery.ReactiveFluentQuery<T> limit(int)
              <R> FluentQuery.ReactiveFluentQuery<R> as(Class<R>)
              Mono<T> one()
              Mono<T> first()
              Flux<T> all()
              Mono<Page<T>> page(Pageable)

            org.springframework.data.repository.reactive.ReactiveCrudRepository<T, ID> : Repository<T, ID>
              <S extends T> Mono<S> save(S)
              <S extends T> Flux<S> saveAll(Iterable<S>)
              <S extends T> Flux<S> saveAll(Publisher<S>)
              Mono<T> findById(ID)
              Mono<T> findById(Publisher<ID>)
              Flux<T> findAll()
              Flux<T> findAllById(Iterable<ID>)
              Flux<T> findAllById(Publisher<ID>)
              Mono<Long> count()

            org.springframework.data.repository.reactive.ReactiveSortingRepository<T, ID> : Repository<T, ID>
              Flux<T> findAll(Sort)

            org.springframework.data.repository.query.ReactiveQueryByExampleExecutor<T>
              <S extends T> Mono<S> findOne(Example<S>)
              <S extends T> Flux<S> findAll(Example<S>)
              <S extends T> Flux<S> findAll(Example<S>, Sort)
              <S extends T, P> P findBy(Example<S>, Function<FluentQuery.ReactiveFluentQuery<S>, P>)

            org.springframework.data.jpa.repository.JpaRepository<T, ID> : org.springframework.data.repository.ListCrudRepository<T, ID>, org.springframework.data.repository.ListPagingAndSortingRepository<T, ID>, org.springframework.data.repository.query.QueryByExampleExecutor<T>
              <S extends T> S saveAndFlush(S)
              <S extends T> List<S> saveAllAndFlush(Iterable<S>)
              T getOne(ID)
              T getById(ID)
              T getReferenceById(ID)
              <S extends T> List<S> findAll(Example<S>)
              <S extends T> List<S> findAll(Example<S>, Sort)

            org.springframework.data.jpa.repository.JpaSpecificationExecutor<T>
              Optional<T> findOne(Specification<T>)
              List<T> findAll(Specification<T>)
              Page<T> findAll(Specification<T>, Pageable)
              List<T> findAll(Specification<T>, Sort)
              long count(Specification<T>)

            org.springframework.data.mongodb.repository.MongoRepository<T, ID> : org.springframework.data.repository.ListCrudRepository<T, ID>, org.springframework.data.repository.ListPagingAndSortingRepository<T, ID>, org.springframework.data.repository.query.QueryByExampleExecutor<T>
              <S extends T> S insert(S)
              <S extends T> List<S> insert(Iterable<S>)
              <S extends T> List<S> findAll(Example<S>)
              <S extends T> List<S> findAll(Example<S>, Sort)

            org.springframework.data.mongodb.repository.ReactiveMongoRepository<T, ID> : org.springframework.data.repository.reactive.ReactiveCrudRepository<T, ID>, org.springframework.data.repository.reactive.ReactiveSortingRepository<T, ID>, org.springframework.data.repository.query.ReactiveQueryByExampleExecutor<T>
              <S extends T> Mono<S> insert(S)
              <S extends T> Flux<S> insert(Iterable<S>)
              <S extends T> Flux<S> insert(Publisher<S>)

            org.springframework.data.domain.Sort
              static Sort by(Object...)
              static Sort unsorted()
              Sort ascending()
              Sort descending()
              Sort and(Sort)

            org.springframework.data.domain.Pageable

            org.springframework.data.domain.PageRequest : Pageable
              static PageRequest of(int, int)
              static PageRequest of(int, int, Sort)
              static PageRequest of(int, int, Object, String...)
              static PageRequest ofSize(int)

            org.springframework.data.domain.Example<T>
              static <E> Example<E> of(E)
              static <E> Example<E> of(E, Object)

            org.springframework.data.jpa.domain.Specification<T>
            """;
}
