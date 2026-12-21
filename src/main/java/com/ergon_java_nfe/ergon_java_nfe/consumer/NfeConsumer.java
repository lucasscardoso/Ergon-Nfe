package com.ergon_java_nfe.ergon_java_nfe.consumer;

import com.ergon_java_nfe.ergon_java_nfe.config.RabbitMQConfig;
import com.ergon_java_nfe.ergon_java_nfe.dto.NfeSolicitacaoDTO;
import com.ergon_java_nfe.ergon_java_nfe.service.PersistenciaNfeService;
import com.ergon_java_nfe.ergon_java_nfe.service.PublicadorResultadoNfe;
import com.ergon_java_nfe.ergon_java_nfe.service.ProcessadorSolicitacaoNfe;
import com.ergon_java_nfe.ergon_java_nfe.service.RegistroSolicitacao;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.time.Instant;

@Component
public class NfeConsumer {

    private static final Logger log = LoggerFactory.getLogger(NfeConsumer.class);
    private static final int VERSAO_CONTRATO_SUPORTADA = 1;

    private final ObjectMapper objectMapper;
    private final Validator validator;
    private final PersistenciaNfeService persistencia;
    private final PublicadorResultadoNfe publicadorResultado;
    private final ProcessadorSolicitacaoNfe processador;

    public NfeConsumer(ObjectMapper objectMapper, Validator validator,
                       PersistenciaNfeService persistencia,
                       PublicadorResultadoNfe publicadorResultado,
                       ProcessadorSolicitacaoNfe processador) {
        this.objectMapper = objectMapper;
        this.validator = validator;
        this.persistencia = persistencia;
        this.publicadorResultado = publicadorResultado;
        this.processador = processador;
    }

    @RabbitListener(queues = RabbitMQConfig.FILA_SOLICITACAO)
    public void receberSolicitacao(String mensagem) {
        log.info("RabbitMQ NF-e: mensagem recebida; fila={}, tamanhoCaracteres={}",
                RabbitMQConfig.FILA_SOLICITACAO, mensagem == null ? 0 : mensagem.length());
        NfeSolicitacaoDTO solicitacao;
        Map<String, Object> payloadCompleto;
        try {
            Object payloadBruto = objectMapper.readValue(mensagem, Object.class);
            if (!(payloadBruto instanceof Map<?, ?> mapaBruto)) {
                throw new IllegalArgumentException("A mensagem precisa ser um objeto JSON");
            }
            Map<String, Object> payloadConvertido = new HashMap<>();
            mapaBruto.forEach((chave, valor) -> {
                if (!(chave instanceof String nome)) {
                    throw new IllegalArgumentException("A mensagem contém uma chave JSON inválida");
                }
                payloadConvertido.put(nome, valor);
            });
            payloadCompleto = payloadConvertido;
            solicitacao = extrairEnvelope(payloadCompleto);
        } catch (Exception e) {
            log.warn("RabbitMQ NF-e: JSON inválido; fila={}, exception={}",
                    RabbitMQConfig.FILA_SOLICITACAO, e.getClass().getSimpleName());
            throw new AmqpRejectAndDontRequeueException("Mensagem JSON inválida", e);
        }

        log.info("NF-e: validando contrato; correlationId={}, solicitacaoId={}, versaoContrato={}",
                solicitacao.correlationId(), solicitacao.solicitacaoId(), solicitacao.versaoContrato());
        Set<ConstraintViolation<NfeSolicitacaoDTO>> erros = validator.validate(solicitacao);
        if (!erros.isEmpty()) {
            String resumo = erros.stream()
                    .map(erro -> erro.getPropertyPath() + ": " + erro.getMessage())
                    .sorted()
                    .reduce((a, b) -> a + "; " + b)
                    .orElse("Contrato inválido");
            log.warn("NF-e: validação do contrato reprovada; correlationId={}, solicitacaoId={}, campos={}",
                    solicitacao.correlationId(), solicitacao.solicitacaoId(), resumo);
            throw new AmqpRejectAndDontRequeueException("Solicitação reprovada na validação");
        }

        if (solicitacao.versaoContrato() != VERSAO_CONTRATO_SUPORTADA) {
            log.warn("NF-e: versão de contrato não suportada; correlationId={}, solicitacaoId={}, versao={}",
                    solicitacao.correlationId(), solicitacao.solicitacaoId(), solicitacao.versaoContrato());
            throw new AmqpRejectAndDontRequeueException("Versão de contrato não suportada");
        }
        log.info("NF-e: contrato validado; correlationId={}, solicitacaoId={}",
                solicitacao.correlationId(), solicitacao.solicitacaoId());

        // A transação do service conclui antes de o listener retornar e permitir ACK.
        // Erros de persistência propagam-se para o container; somente mensagens
        // definitivamente inválidas são rejeitadas sem requeue para seguirem à DLQ.
        RegistroSolicitacao registro = persistencia.receber(
                solicitacao.solicitacaoId(), solicitacao.correlationId(), payloadCompleto);
        log.info("NF-e: solicitação persistida; correlationId={}, solicitacaoId={}, nova={}",
                solicitacao.correlationId(), solicitacao.solicitacaoId(), registro.criada());

        // Reenvia o ACK funcional também em entregas duplicadas: se a publicação
        // anterior falhou depois do commit, o redelivery recupera o retorno.
        publicadorResultado.publicar(solicitacao.solicitacaoId(), solicitacao.correlationId(),
                "RECEBIDO_PELO_MOTOR", "RECEBIDA", "Solicitação persistida no serviço fiscal; ainda não processada nem transmitida.");
        log.info("RabbitMQ NF-e: confirmação funcional publicada; correlationId={}, solicitacaoId={}, status=RECEBIDO_PELO_MOTOR",
                solicitacao.correlationId(), solicitacao.solicitacaoId());

        processador.processar(payloadCompleto, registro);

        log.info("RabbitMQ NF-e: mensagem concluída pelo consumidor; correlationId={}, solicitacaoId={}",
                solicitacao.correlationId(), solicitacao.solicitacaoId());
    }

    private NfeSolicitacaoDTO extrairEnvelope(Map<String, Object> payload) {
        String solicitacaoId = texto(payload.get("solicitacaoId"));
        String correlationId = texto(payload.get("correlationId"));
        Integer versao = inteiro(payload.get("versaoContrato"));
        Instant data = null;
        Object valorData = payload.get("dataSolicitacao");
        if (valorData instanceof String textoData) {
            data = Instant.parse(textoData);
        }
        return new NfeSolicitacaoDTO(solicitacaoId, correlationId, versao, data);
    }

    private String texto(Object valor) {
        return valor instanceof String texto ? texto : null;
    }

    private Integer inteiro(Object valor) {
        if (!(valor instanceof Number numero)) return null;
        long convertido = numero.longValue();
        if (convertido < Integer.MIN_VALUE || convertido > Integer.MAX_VALUE
                || numero.doubleValue() != convertido) return null;
        return (int) convertido;
    }
}
