package com.ergon_java_nfe.ergon_java_nfe.service;

import com.ergon_java_nfe.ergon_java_nfe.config.RabbitMQConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Publica eventos de retorno sem incluir XML, certificado ou dados sensíveis. */
@Component
public class PublicadorResultadoNfe {
    private static final Logger log = LoggerFactory.getLogger(PublicadorResultadoNfe.class);
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;

    public PublicadorResultadoNfe(RabbitTemplate rabbitTemplate, ObjectMapper objectMapper) {
        this.rabbitTemplate = rabbitTemplate;
        this.objectMapper = objectMapper;
    }

    public void publicar(String solicitacaoId, String correlationId, String status,
                         String codigo, String motivo) {
        publicar(solicitacaoId, correlationId, status, codigo, motivo, Map.of());
    }

    public void publicar(String solicitacaoId, String correlationId, String status,
                         String codigo, String motivo, Map<String, Object> detalhes) {
        Map<String, Object> resultado = new LinkedHashMap<>();
        resultado.put("codigo", codigo);
        resultado.put("motivo", motivo);
        if (detalhes != null) resultado.putAll(detalhes);
        Map<String, Object> evento = new LinkedHashMap<>();
        evento.put("solicitacaoId", solicitacaoId);
        evento.put("correlationId", correlationId);
        evento.put("versaoContrato", 1);
        evento.put("eventoEm", Instant.now().toString());
        evento.put("status", status);
        evento.put("resultado", resultado);
        try {
            rabbitTemplate.convertAndSend("", RabbitMQConfig.FILA_RESULTADO,
                    objectMapper.writeValueAsString(evento), message -> {
                message.getMessageProperties().setMessageId(correlationId + ":" + status);
                message.getMessageProperties().setCorrelationId(correlationId);
                message.getMessageProperties().setDeliveryMode(MessageDeliveryMode.PERSISTENT);
                message.getMessageProperties().setContentType(MessageProperties.CONTENT_TYPE_JSON);
                return message;
            });
            log.info("RabbitMQ NF-e: evento de resultado enviado; fila={}, correlationId={}, solicitacaoId={}, status={}, codigo={}",
                    RabbitMQConfig.FILA_RESULTADO, correlationId, solicitacaoId, status, codigo);
        } catch (RuntimeException e) {
            log.error("RabbitMQ NF-e: falha ao publicar evento de resultado; fila={}, correlationId={}, solicitacaoId={}, status={}, exception={}",
                    RabbitMQConfig.FILA_RESULTADO, correlationId, solicitacaoId, status, e.getClass().getSimpleName());
            throw e;
        }
    }
}
