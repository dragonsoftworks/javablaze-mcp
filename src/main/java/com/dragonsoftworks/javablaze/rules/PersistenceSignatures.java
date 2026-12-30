package com.dragonsoftworks.javablaze.rules;

/** The signatures of Spring's JDBC and transaction templates and of JPA's typed queries. */
final class PersistenceSignatures {

    private PersistenceSignatures() {}

    static final String JDBC =
            """
            org.springframework.jdbc.core.RowMapper<T>
              abstract T mapRow(ResultSet, int)

            org.springframework.jdbc.core.ResultSetExtractor<T>
              abstract T extractData(ResultSet)

            org.springframework.jdbc.core.RowCallbackHandler
              abstract void processRow(ResultSet)

            org.springframework.jdbc.core.JdbcOperations
              <E> E queryForObject(String, Class<E>, Object...)
              <E> E queryForObject(String, Object[], Class<E>)
              <E> E queryForObject(String, RowMapper<E>, Object...)
              <E> E queryForObject(String, Object[], RowMapper<E>)
              <E> List<E> queryForList(String, Class<E>, Object...)
              <E> List<E> queryForList(String, Object[], Class<E>)
              <E> List<E> query(String, RowMapper<E>, Object...)
              <E> List<E> query(String, Object[], RowMapper<E>)
              <E> E query(String, ResultSetExtractor<E>, Object...)
              void query(String, RowCallbackHandler, Object...)
              <E> Stream<E> queryForStream(String, RowMapper<E>, Object...)

            org.springframework.jdbc.core.JdbcTemplate : JdbcOperations

            org.springframework.jdbc.core.namedparam.NamedParameterJdbcOperations
              <E> E queryForObject(String, Object, Class<E>)
              <E> E queryForObject(String, Object, RowMapper<E>)
              <E> List<E> queryForList(String, Object, Class<E>)
              <E> List<E> query(String, RowMapper<E>)
              <E> List<E> query(String, Object, RowMapper<E>)
              <E> E query(String, ResultSetExtractor<E>)
              <E> E query(String, Object, ResultSetExtractor<E>)
              void query(String, RowCallbackHandler)
              void query(String, Object, RowCallbackHandler)
              <E> Stream<E> queryForStream(String, Object, RowMapper<E>)

            org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate : NamedParameterJdbcOperations

            org.springframework.jdbc.core.simple.JdbcClient
              JdbcClient.StatementSpec sql(String)

            org.springframework.jdbc.core.simple.JdbcClient.StatementSpec
              JdbcClient.StatementSpec param(Object...)
              JdbcClient.StatementSpec params(Object...)
              <E> JdbcClient.MappedQuerySpec<E> query(Class<E>)
              <E> JdbcClient.MappedQuerySpec<E> query(RowMapper<E>)
              <E> E query(ResultSetExtractor<E>)
              void query(RowCallbackHandler)

            org.springframework.jdbc.core.simple.JdbcClient.MappedQuerySpec<T>
              T single()
              Optional<T> optional()
              List<T> list()
              Stream<T> stream()

            org.springframework.transaction.support.TransactionCallback<T>
              abstract T doInTransaction(TransactionStatus)

            org.springframework.transaction.support.TransactionOperations
              <E> E execute(TransactionCallback<E>)

            org.springframework.transaction.support.TransactionTemplate : TransactionOperations

            jakarta.persistence.TypedQuery<X>
              List<X> getResultList()
              Stream<X> getResultStream()
              X getSingleResult()
              X getSingleResultOrNull()
              jakarta.persistence.TypedQuery<X> setParameter(Object, Object)
              jakarta.persistence.TypedQuery<X> setMaxResults(int)
              jakarta.persistence.TypedQuery<X> setFirstResult(int)

            javax.persistence.TypedQuery<X>
              List<X> getResultList()
              Stream<X> getResultStream()
              X getSingleResult()
              javax.persistence.TypedQuery<X> setParameter(Object, Object)
              javax.persistence.TypedQuery<X> setMaxResults(int)
              javax.persistence.TypedQuery<X> setFirstResult(int)
            """;
}
