package com.dragonsoftworks.javablaze.verbs;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.dragonsoftworks.javablaze.FlatRows;
import com.dragonsoftworks.javablaze.index.SourceIndex;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

/** Kafka, Spring messaging, Redis, Cache and Mongo calls give back the source types they hold. */
class DataMessagingTypingTest {

    @Test
    void dataAndMessagingLibrariesKeepTheirTypes(@TempDir Path root) throws Exception {
        Fixtures.write(
                root,
                "src/main/java/p/Item.java",
                "package p; public class Item { public String getA() { return \"\"; } }");
        Fixtures.write(
                root,
                "src/main/java/p/Noise.java",
                "package p; public class Noise { public String getA() { return \"\"; } }");
        Fixtures.write(
                root,
                "src/main/java/p/Use.java",
                """
                package p;
                import org.apache.kafka.clients.consumer.ConsumerRecord;
                import org.apache.kafka.clients.producer.ProducerRecord;
                import org.springframework.kafka.support.SendResult;
                import org.springframework.kafka.core.KafkaTemplate;
                import org.springframework.messaging.Message;
                import org.springframework.messaging.support.MessageBuilder;
                import org.springframework.data.redis.core.*;
                import org.springframework.cache.Cache;
                import org.springframework.data.mongodb.core.MongoTemplate;
                import org.springframework.data.mongodb.core.query.Query;
                class Use {
                  ConsumerRecord<String, Item> record;
                  ProducerRecord<String, Item> outgoing;
                  SendResult<String, Item> result;
                  KafkaTemplate<String, Item> kafka;
                  Message<Item> message;
                  RedisTemplate<String, Item> redis;
                  ValueOperations<String, Item> values;
                  HashOperations<String, String, Item> hashes;
                  ListOperations<String, Item> lists;
                  SetOperations<String, Item> sets;
                  Cache cache;
                  MongoTemplate mongo;
                  Item item;
                  Query query;
                  void c0() { record.value().getA(); }
                  void c1() { outgoing.value().getA(); }
                  void c2() { result.getProducerRecord().value().getA(); }
                  void c3() { kafka.send("topic", item).get().getProducerRecord().value().getA(); }
                  void c4() { message.getPayload().getA(); }
                  void c5() { MessageBuilder.withPayload(item).build().getPayload().getA(); }
                  void c6() {
                    MessageBuilder.withPayload(item).setHeader("k", "v").build().getPayload().getA();
                  }
                  void c7() { redis.opsForValue().get("k").getA(); }
                  void c8() { values.get("k").getA(); }
                  void c9() { hashes.get("h", "f").getA(); }
                  void c10() { hashes.entries("h").values().forEach(v -> v.getA()); }
                  void c11() { lists.index("l", 0).getA(); }
                  void c12() { lists.range("l", 0, 1).get(0).getA(); }
                  void c13() { sets.members("s").iterator().next().getA(); }
                  void c14() { redis.opsForList().index("l", 0).getA(); }
                  void c15() { redis.opsForSet().members("s").iterator().next().getA(); }
                  void c16() { cache.get("k", Item.class).getA(); }
                  void c17() { cache.get("k", () -> item).getA(); }
                  void c18() { mongo.findAll(Item.class).get(0).getA(); }
                  void c19() { mongo.findById("id", Item.class).getA(); }
                  void c20() { mongo.find(query, Item.class).get(0).getA(); }
                  void c21() { mongo.findOne(query, Item.class).getA(); }
                  void c22() { mongo.save(item).getA(); }
                  void c23() { mongo.save(item, "items").getA(); }
                }
                """);
        String out =
                FlatRows.of(new Grammar(SourceIndex.build(root, 2)).answer("used_by Item.getA"));
        for (int i = 0; i <= 23; i++) {
            assertTrue(out.contains("Use.c" + i + "()"), "c" + i + " in " + out);
        }
    }
}
