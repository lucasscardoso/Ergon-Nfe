package com.ergon_java_nfe.ergon_java_nfe.consumer;

import com.ergon_java_nfe.ergon_java_nfe.config.RabbitMQConfig;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeConfiguracoesFactory;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway;
import com.ergon_java_nfe.ergon_java_nfe.service.PublicadorResultadoNfe;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class CancelamentoNfeConsumer {
    private static final Logger log = LoggerFactory.getLogger(CancelamentoNfeConsumer.class);
    private final ObjectMapper mapper;
    private final JavaNfeProperties properties;
    private final JavaNfeConfiguracoesFactory configuracoes;
    private final JavaNfeGateway gateway;
    private final PublicadorResultadoNfe resultados;

    public CancelamentoNfeConsumer(ObjectMapper mapper, JavaNfeProperties properties,
            JavaNfeConfiguracoesFactory configuracoes, JavaNfeGateway gateway,
            PublicadorResultadoNfe resultados) {
        this.mapper = mapper; this.properties = properties; this.configuracoes = configuracoes;
        this.gateway = gateway; this.resultados = resultados;
    }

    @RabbitListener(queues = RabbitMQConfig.FILA_CANCELAMENTO)
    public void receber(String mensagem) {
        Map<?, ?> payload;
        try {
            Object valor = mapper.readValue(mensagem, Object.class);
            if (!(valor instanceof Map<?, ?> mapa)) throw new IllegalArgumentException("JSON precisa ser objeto");
            payload = mapa;
        } catch (Exception e) {
            log.error("NF-e: pedido de cancelamento rejeitado; etapa=LEITURA_JSON, exception={}", e.getClass().getSimpleName());
            throw new AmqpRejectAndDontRequeueException("Pedido de cancelamento inválido", e);
        }

        String cancelamentoId = texto(payload, "cancelamentoId");
        String solicitacaoFiscalId = texto(payload, "solicitacaoFiscalId");
        String correlationId = texto(payload, "correlationId");
        try {
            exigir(cancelamentoId, solicitacaoFiscalId, correlationId,
                    texto(payload, "chaveAcesso"), texto(payload, "protocolo"),
                    texto(payload, "cnpjEmitente"), texto(payload, "motivo"));
            if (!properties.isTransmissaoHabilitada()) {
                throw new IllegalStateException("Cancelamento SEFAZ bloqueado: transmissão não habilitada para o ambiente "
                        + properties.getAmbiente());
            }
            log.info("NF-e: iniciando evento de cancelamento; etapa=CONFIGURACAO_SEFAZ, correlationId={}, cancelamentoId={}",
                    correlationId, cancelamentoId);
            var retorno = gateway.cancelar(configuracoes.criar(), texto(payload, "chaveAcesso"),
                    texto(payload, "protocolo"), texto(payload, "cnpjEmitente"), texto(payload, "motivo"));
            boolean cancelado = "135".equals(retorno.codigo()) || "155".equals(retorno.codigo());
            String status = cancelado ? "CANCELADO" : "REJEITADO";
            Map<String, Object> detalhes = new LinkedHashMap<>();
            detalhes.put("operacao", "CANCELAMENTO");
            detalhes.put("cancelamentoId", cancelamentoId);
            detalhes.put("solicitacaoFiscalId", solicitacaoFiscalId);
            if (retorno.protocolo() != null) detalhes.put("protocoloCancelamento", retorno.protocolo());
            if (retorno.chaveAcesso() != null) detalhes.put("chaveAcesso", retorno.chaveAcesso());
            resultados.publicar(cancelamentoId, correlationId, status, retorno.codigo(), retorno.motivo(), detalhes);
            log.info("SEFAZ: evento de cancelamento concluído; status={}, codigo={}, correlationId={}, cancelamentoId={}",
                    status, retorno.codigo(), correlationId, cancelamentoId);
        } catch (Exception e) {
            String motivo = e.getMessage() == null ? "Falha técnica no envio do evento de cancelamento" : e.getMessage();
            motivo = motivo.replaceAll("[\\r\\n\\t]", " ");
            if (motivo.length() > 255) motivo = motivo.substring(0, 255);
            Map<String, Object> detalhes = Map.of("operacao", "CANCELAMENTO", "cancelamentoId", cancelamentoId,
                    "solicitacaoFiscalId", solicitacaoFiscalId);
            resultados.publicar(cancelamentoId, correlationId, "ERRO", "FALHA_CANCELAMENTO", motivo, detalhes);
            log.error("NF-e: evento de cancelamento falhou; etapa=ENVIO_SEFAZ, correlationId={}, cancelamentoId={}, exception={}, motivo={}",
                    correlationId, cancelamentoId, e.getClass().getSimpleName(), motivo);
        }
    }

    private void exigir(String... campos) {
        for (String campo : campos) if (campo == null || campo.isBlank())
            throw new IllegalArgumentException("Pedido de cancelamento contém campo obrigatório vazio");
        if (!campos[3].matches("[0-9]{44}") || !campos[5].matches("[0-9]{14}")
                || campos[6].trim().length() < 15 || campos[6].trim().length() > 255)
            throw new IllegalArgumentException("Chave, CNPJ ou motivo do cancelamento inválido");
    }

    private String texto(Map<?, ?> payload, String campo) {
        Object valor = payload.get(campo);
        return valor instanceof String texto ? texto.trim() : "";
    }
}
