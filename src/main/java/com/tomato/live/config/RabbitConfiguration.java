package com.tomato.live.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Configuration
public class RabbitConfiguration {

    public static final String EVENTS_EXCHANGE = "tomato.events";
    public static final String DISPATCH_QUEUE = "tomato.dispatch.requested";
    public static final String DISPATCH_ROUTING_KEY = "dispatch.requested";
    private static final String DEAD_LETTER_EXCHANGE = "tomato.events.dlx";
    private static final String DEAD_LETTER_QUEUE = "tomato.dispatch.dead";

    @Bean
    public TopicExchange eventsExchange() {
        return new TopicExchange(EVENTS_EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange deadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
    }

    @Bean
    public Queue dispatchRequestedQueue() {
        return new Queue(DISPATCH_QUEUE, true, false, false, Map.of(
                "x-dead-letter-exchange", DEAD_LETTER_EXCHANGE,
                "x-dead-letter-routing-key", "dispatch.dead"));
    }

    @Bean
    public Queue dispatchDeadLetterQueue() {
        return new Queue(DEAD_LETTER_QUEUE, true);
    }

    @Bean
    public Binding dispatchRequestedBinding(Queue dispatchRequestedQueue, TopicExchange eventsExchange) {
        return BindingBuilder.bind(dispatchRequestedQueue).to(eventsExchange).with(DISPATCH_ROUTING_KEY);
    }

    @Bean
    public Binding dispatchDeadLetterBinding(Queue dispatchDeadLetterQueue, DirectExchange deadLetterExchange) {
        return BindingBuilder.bind(dispatchDeadLetterQueue).to(deadLetterExchange).with("dispatch.dead");
    }

    @Bean
    public MessageConverter rabbitMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter messageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter);
        template.setMandatory(true);
        return template;
    }
}