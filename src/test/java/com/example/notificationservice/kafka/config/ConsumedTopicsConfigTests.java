package com.example.notificationservice.kafka.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.novabank.contracts.constants.KafkaTopics;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.Test;

class ConsumedTopicsConfigTests {

  @Test
  void consumedTopicsAreDeclaredWithConfiguredPartitionsAndReplicas() {
    ConsumedTopicsConfig config = new ConsumedTopicsConfig();
    NewTopic t1 = config.consumedUserRegisteredTopic(3, 1);
    assertEquals(KafkaTopics.USER_REGISTERED, t1.name());
    assertEquals(3, t1.numPartitions());
    assertEquals((short) 1, t1.replicationFactor());    NewTopic t2 = config.consumedAccountBalanceChangedTopic(3, 1);
    assertEquals(KafkaTopics.ACCOUNT_BALANCE_CHANGED, t2.name());
    assertEquals(3, t2.numPartitions());
    assertEquals((short) 1, t2.replicationFactor());
  }
}