package com.ergon_java_nfe.ergon_java_nfe.config;

import org.springframework.amqp.core.Queue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RabbitMQConfig {

    public static final String FILA_SOLICITACAO = "nfe.solicitacao";

    @Bean
    public Queue filaSolicitacao() {
        return new Queue(FILA_SOLICITACAO, true);
    }
}