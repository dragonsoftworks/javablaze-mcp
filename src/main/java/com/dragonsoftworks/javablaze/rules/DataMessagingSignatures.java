package com.dragonsoftworks.javablaze.rules;

/** The signatures of Kafka, Spring messaging, Redis, Spring Cache and MongoTemplate. */
final class DataMessagingSignatures {

    private DataMessagingSignatures() {}

    static final String MESSAGING =
            """
            org.apache.kafka.clients.consumer.ConsumerRecord<K, V>
              K key()
              V value()
              String topic()
              int partition()
              long offset()
              long timestamp()

            org.apache.kafka.clients.producer.ProducerRecord<K, V>
              K key()
              V value()
              String topic()
              Long timestamp()
              Integer partition()

            org.apache.kafka.clients.producer.RecordMetadata

            org.springframework.kafka.support.SendResult<K, V>
              void <init>(ProducerRecord<K, V>, RecordMetadata)
              ProducerRecord<K, V> getProducerRecord()
              RecordMetadata getRecordMetadata()

            org.springframework.kafka.core.KafkaOperations<K, V>
              CompletableFuture<SendResult<K, V>> sendDefault(V)
              CompletableFuture<SendResult<K, V>> sendDefault(K, V)
              CompletableFuture<SendResult<K, V>> send(String, V)
              CompletableFuture<SendResult<K, V>> send(String, K, V)
              CompletableFuture<SendResult<K, V>> send(String, Integer, K, V)
              CompletableFuture<SendResult<K, V>> send(ProducerRecord<K, V>)
              CompletableFuture<SendResult<K, V>> send(Message<?>)

            org.springframework.kafka.core.KafkaTemplate<K, V> : KafkaOperations<K, V>

            org.springframework.messaging.Message<T>
              T getPayload()
              MessageHeaders getHeaders()

            org.springframework.messaging.MessageHeaders

            org.springframework.messaging.support.MessageBuilder<T>
              MessageBuilder<T> setHeader(String, Object)
              MessageBuilder<T> setHeaderIfAbsent(String, Object)
              MessageBuilder<T> removeHeaders(String...)
              MessageBuilder<T> copyHeaders(Map<String, ?>)
              MessageBuilder<T> setReplyChannelName(String)
              MessageBuilder<T> setErrorChannelName(String)
              Message<T> build()
              static <T> MessageBuilder<T> withPayload(T)
              static <T> MessageBuilder<T> fromMessage(Message<T>)
              static <T> Message<T> createMessage(T, MessageHeaders)

            org.springframework.messaging.support.GenericMessage<T> : Message<T>
              void <init>(T)
              void <init>(T, Map<String, Object>)
              void <init>(T, MessageHeaders)
            """;

    static final String REDIS =
            """
            org.springframework.data.redis.core.RedisOperations<K, V>
              ValueOperations<K, V> opsForValue()
              <HK, HV> HashOperations<K, HK, HV> opsForHash()
              ListOperations<K, V> opsForList()
              SetOperations<K, V> opsForSet()
              Boolean hasKey(K)
              Boolean delete(K)
              Set<K> keys(K)

            org.springframework.data.redis.core.RedisTemplate<K, V> : RedisOperations<K, V>

            org.springframework.data.redis.core.ValueOperations<K, V>
              void set(K, V)
              void set(K, V, long)
              V get(Object)
              V getAndDelete(K)
              V getAndSet(K, V)
              List<V> multiGet(Collection<K>)
              Long increment(K)
              Long increment(K, long)
              Long size(K)

            org.springframework.data.redis.core.HashOperations<H, HK, HV>
              Long delete(H, Object...)
              Boolean hasKey(H, Object)
              HV get(H, Object)
              List<HV> multiGet(H, Collection<HK>)
              Set<HK> keys(H)
              Long size(H)
              void put(H, HK, HV)
              List<HV> values(H)
              Map<HK, HV> entries(H)

            org.springframework.data.redis.core.ListOperations<K, V>
              List<V> range(K, long, long)
              Long size(K)
              Long leftPush(K, V)
              Long leftPushAll(K, V...)
              Long leftPushAll(K, Collection<V>)
              Long rightPush(K, V)
              Long rightPushAll(K, V...)
              Long rightPushAll(K, Collection<V>)
              V index(K, long)
              V leftPop(K)
              V rightPop(K)
              V rightPopAndLeftPush(K, K)

            org.springframework.data.redis.core.SetOperations<K, V>
              Long add(K, V...)
              Long remove(K, Object...)
              V pop(K)
              List<V> pop(K, long)
              Long size(K)
              Boolean isMember(K, Object)
              Set<V> members(K)
            """;

    static final String CACHE =
            """
            org.springframework.cache.Cache
              String getName()
              Cache.ValueWrapper get(Object)
              <T> T get(Object, Class<T>)
              <T> T get(Object, Callable<T>)
              void put(Object, Object)
              void evict(Object)
              void clear()

            org.springframework.cache.Cache.ValueWrapper
              Object get()

            org.springframework.cache.CacheManager
              Cache getCache(String)
              Collection<String> getCacheNames()
            """;

    static final String MONGO =
            """
            org.springframework.data.mongodb.core.query.Query

            org.springframework.data.mongodb.core.MongoTemplate
              <T> List<T> findAll(Class<T>)
              <T> List<T> findAll(Class<T>, String)
              <T> T findById(Object, Class<T>)
              <T> T findById(Object, Class<T>, String)
              <T> List<T> find(Query, Class<T>)
              <T> List<T> find(Query, Class<T>, String)
              <T> T findOne(Query, Class<T>)
              <T> T findOne(Query, Class<T>, String)
              <T> T save(T)
              <T> T save(T, String)
              <T> T insert(T)
              <T> T insert(T, String)
            """;
}
