package com.ergon_java_nfe.ergon_java_nfe.consumer;


import com.ergon_java_nfe.ergon_java_nfe.config.RabbitMQConfig;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Component
public class NfeConsumer {

    @RabbitListener(queues = RabbitMQConfig.FILA_SOLICITACAO)
    public void receberSolicitacao(String mensagem) {

        System.out.println("================================");
        System.out.println("SOLICITACAO DE NFE RECEBIDA");
        System.out.println("================================");
        System.out.println("Mensagem: " + mensagem);
    }
}
