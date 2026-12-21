package com.ergon_java_nfe.ergon_java_nfe.service;

import br.com.swconsultoria.nfe.dom.ConfiguracoesNfe;
import br.com.swconsultoria.nfe.exception.NfeException;
import br.com.swconsultoria.nfe.schemas.TEnviNFe;
import com.ergon_java_nfe.ergon_java_nfe.exception.PreparacaoFiscalException;
import com.ergon_java_nfe.ergon_java_nfe.model.AmbienteFiscal;
import com.ergon_java_nfe.ergon_java_nfe.model.Documento;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusDocumento;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.service.PersistenciaNfeService;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway;
import com.ergon_java_nfe.ergon_java_nfe.storage.TipoXmlFiscal;
import com.ergon_java_nfe.ergon_java_nfe.storage.XmlFiscalStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.xml.bind.JAXBException;
import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Executa as etapas locais sem transmitir o documento à SEFAZ. */
@Service
public class PreparacaoFiscalService {
    private static final Logger log = LoggerFactory.getLogger(PreparacaoFiscalService.class);

    private final PersistenciaNfeService persistencia;
    private final JavaNfeGateway javaNfe;
    private final XmlFiscalStorage storage;

    public PreparacaoFiscalService(PersistenciaNfeService persistencia, JavaNfeGateway javaNfe,
                                  XmlFiscalStorage storage) {
        this.persistencia = persistencia;
        this.javaNfe = javaNfe;
        this.storage = storage;
    }

    /**
     * Reserva a solicitação contra consumidores concorrentes, gera, valida e
     * assina um envelope fiscal já mapeado. A montagem de TEnviNFe a partir do
     * payload depende do contrato fiscal aprovado e é mantida fora deste serviço.
     */
    public Optional<XmlFiscalAssinado> preparar(UUID solicitacaoInternaId,
                                                 AmbienteFiscal ambiente,
                                                 ConfiguracoesNfe configuracoes,
                                                 TEnviNFe envelope) {
        DocumentoEmProcessamento inicio = persistencia.tentarIniciarProcessamento(
                solicitacaoInternaId, ambiente);
        if (!inicio.iniciado()) return Optional.empty();

        Documento documento = inicio.documento();
        String etapa = "GERACAO_XML";
        long inicioMs = System.currentTimeMillis();
        log.info("NF-e: iniciando geração do XML; solicitacaoId={}, documentoId={}, ambiente={}",
                solicitacaoInternaId, documento.getId(), ambiente);
        try {
            java.time.Instant instanteFiscal = java.time.Instant.now();
            String xmlGerado = javaNfe.gerarXml(envelope);
            log.info("NF-e: XML gerado em memória; solicitacaoId={}, documentoId={}", solicitacaoInternaId, documento.getId());
            persistencia.registrarEvento(solicitacaoInternaId, documento.getId(),
                    "DOCUMENTO_GERADO", null, "Envelope NF-e gerado", null);

            etapa = "ASSINATURA_CERTIFICADO_A1";
            log.info("NF-e: XML gerado; iniciando assinatura digital; solicitacaoId={}, documentoId={}",
                    solicitacaoInternaId, documento.getId());
            String xmlAssinado = javaNfe.assinarXml(configuracoes, xmlGerado);

            etapa = "VALIDACAO_SCHEMA";
            log.info("NF-e: validando XML assinado contra o schema de envio; solicitacaoId={}, documentoId={}", solicitacaoInternaId, documento.getId());
            if (!javaNfe.validarXml(configuracoes, xmlAssinado)) {
                log.warn("NF-e: validação de schema reprovada; solicitacaoId={}, documentoId={}", solicitacaoInternaId, documento.getId());
                persistencia.registrarEvento(solicitacaoInternaId, documento.getId(),
                        "VALIDACAO_REPROVADA", null, "XML reprovado na validação de schema", null);
                throw new PreparacaoFiscalException("XML fiscal reprovado na validação de schema");
            }
            persistencia.registrarEvento(solicitacaoInternaId, documento.getId(),
                    "XML_VALIDADO", null, "XML validado contra o schema configurado", null);

            etapa = "ARMAZENAMENTO_XML";
            log.info("NF-e: assinatura concluída; armazenando XML gerado e assinado; solicitacaoId={}, documentoId={}",
                    solicitacaoInternaId, documento.getId());
            String caminhoGerado = storage.armazenar(ambiente, instanteFiscal,
                    documento.getId(), TipoXmlFiscal.GERADO, xmlGerado);
            String caminhoAssinado = storage.armazenar(ambiente, instanteFiscal,
                    documento.getId(), TipoXmlFiscal.ASSINADO, xmlAssinado);
            persistencia.registrarCaminhosXml(documento.getId(), caminhoGerado, caminhoAssinado);
            persistencia.atualizarStatusDocumento(documento.getId(), StatusDocumento.ASSINADO);
            persistencia.registrarEvento(solicitacaoInternaId, documento.getId(),
                    "XML_ASSINADO", null, "XML assinado com o certificado configurado", null);
            log.info("NF-e: XMLs armazenados; processamento concluído sem transmissão; solicitacaoId={}, documentoId={}, duracaoMs={}",
                    solicitacaoInternaId, documento.getId(), System.currentTimeMillis() - inicioMs);
            return Optional.of(new XmlFiscalAssinado(documento.getId(), xmlGerado, xmlAssinado,
                    caminhoGerado, caminhoAssinado));
        } catch (PreparacaoFiscalException e) {
            log.error("NF-e: etapa {} falhou; solicitacaoId={}, documentoId={}, motivo={}",
                    etapa, solicitacaoInternaId, documento.getId(), e.getMessage());
            marcarFalha(solicitacaoInternaId, documento.getId(), StatusSolicitacao.FALHA,
                    "Preparação fiscal reprovada");
            throw e;
        } catch (JAXBException | NfeException | IOException | RuntimeException e) {
            log.error("NF-e: etapa {} falhou por erro técnico; solicitacaoId={}, documentoId={}, exception={}",
                    etapa, solicitacaoInternaId, documento.getId(), e.getClass().getSimpleName());
            marcarFalha(solicitacaoInternaId, documento.getId(), StatusSolicitacao.FALHA,
                    "Falha técnica durante a preparação fiscal");
            // Não propaga mensagens da biblioteca, que podem carregar conteúdo fiscal ou técnico sensível.
            throw new PreparacaoFiscalException("Falha técnica durante a preparação fiscal");
        }
    }

    private void marcarFalha(UUID solicitacaoId, UUID documentoId,
                             StatusSolicitacao status, String descricao) {
        persistencia.atualizarStatus(solicitacaoId, status, descricao);
        persistencia.registrarEvento(solicitacaoId, documentoId,
                "ERRO_PROCESSAMENTO", null, descricao, Map.of("etapa", "PREPARACAO_FISCAL"));
    }
}
