
package com.ergon_java_nfe.ergon_java_nfe.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    public static final String FILA_SOLICITACAO = "nfe.solicitacao";
    public static final String FILA_DLQ = "nfe.solicitacao.dlq";
    public static final String FILA_RESULTADO = "nfe.resultado";
    public static final String FILA_CANCELAMENTO = "nfe.cancelamento";

    public static final String EXCHANGE_DLQ = "nfe.dlx";
    public static final String ROUTING_KEY_DLQ = "nfe.solicitacao.dlq";

    @Bean
    public DirectExchange exchangeDlq() {
        return new DirectExchange(EXCHANGE_DLQ, true, false);
    }

    @Bean
    public Queue filaDlq() {
        return QueueBuilder.durable(FILA_DLQ).build();
    }

    @Bean
    public Binding bindingDlq() {
        return BindingBuilder
                .bind(filaDlq())
                .to(exchangeDlq())
                .with(ROUTING_KEY_DLQ);
    }

    @Bean
    public Queue filaSolicitacao() {
        return QueueBuilder
                .durable(FILA_SOLICITACAO)
                .deadLetterExchange(EXCHANGE_DLQ)
                .deadLetterRoutingKey(ROUTING_KEY_DLQ)
                .build();
    }

    @Bean
    public Queue filaResultado() {
        return QueueBuilder.durable(FILA_RESULTADO).build();
    }

    @Bean
    public Queue filaCancelamento() {
        return QueueBuilder.durable(FILA_CANCELAMENTO).build();
    }
}
