package br.ufpb.iago.backend.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitTopologyConfig {

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(MessagingConstants.EXCHANGE_EVENTS, true, false);
    }

    @Bean
    public DirectExchange retryExchange() {
        return new DirectExchange(MessagingConstants.EXCHANGE_RETRY, true, false);
    }

    @Bean
    public DirectExchange dlxExchange() {
        return new DirectExchange(MessagingConstants.EXCHANGE_DLX, true, false);
    }

    @Bean
    public Queue notificationsQueue() {
        return QueueBuilder.durable(MessagingConstants.QUEUE_NOTIFICATIONS).build();
    }

    @Bean
    public Queue notificationsRetry1Queue(@Value("${titureco.messaging.retry.delay-1-ms:5000}") int delay1Ms) {
        return QueueBuilder.durable(MessagingConstants.QUEUE_RETRY_1)
                .ttl(delay1Ms)
                .deadLetterExchange(MessagingConstants.EXCHANGE_EVENTS)
                .deadLetterRoutingKey(MessagingConstants.ROUTING_KEY_RETRY_DEAD_LETTER)
                .build();
    }

    @Bean
    public Queue notificationsRetry2Queue(@Value("${titureco.messaging.retry.delay-2-ms:30000}") int delay2Ms) {
        return QueueBuilder.durable(MessagingConstants.QUEUE_RETRY_2)
                .ttl(delay2Ms)
                .deadLetterExchange(MessagingConstants.EXCHANGE_EVENTS)
                .deadLetterRoutingKey(MessagingConstants.ROUTING_KEY_RETRY_DEAD_LETTER)
                .build();
    }

    @Bean
    public Queue notificationsDlq() {
        return QueueBuilder.durable(MessagingConstants.QUEUE_DLQ).build();
    }

    @Bean
    public Binding notificationsBinding(Queue notificationsQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(notificationsQueue)
                .to(eventsExchange)
                .with(MessagingConstants.ROUTING_KEY_PATTERN_V1);
    }

    @Bean
    public Binding retry1Binding(Queue notificationsRetry1Queue, DirectExchange retryExchange) {
        return BindingBuilder.bind(notificationsRetry1Queue)
                .to(retryExchange)
                .with(MessagingConstants.ROUTING_KEY_RETRY_1);
    }

    @Bean
    public Binding retry2Binding(Queue notificationsRetry2Queue, DirectExchange retryExchange) {
        return BindingBuilder.bind(notificationsRetry2Queue)
                .to(retryExchange)
                .with(MessagingConstants.ROUTING_KEY_RETRY_2);
    }

    @Bean
    public Binding dlqBinding(Queue notificationsDlq, DirectExchange dlxExchange) {
        return BindingBuilder.bind(notificationsDlq)
                .to(dlxExchange)
                .with(MessagingConstants.ROUTING_KEY_DLQ);
    }
}
