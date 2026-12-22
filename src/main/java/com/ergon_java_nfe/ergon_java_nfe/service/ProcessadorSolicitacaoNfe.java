package com.ergon_java_nfe.ergon_java_nfe.service;

import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeConfiguracoesFactory;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.mapper.NfePayloadMapper;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway;
import com.ergon_java_nfe.ergon_java_nfe.model.AmbienteFiscal;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusDocumento;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.storage.TipoXmlFiscal;
import com.ergon_java_nfe.ergon_java_nfe.storage.XmlFiscalStorage;
import com.ergon_java_nfe.ergon_java_nfe.exception.CatalogoRejeicoesSefaz;
import com.ergon_java_nfe.ergon_java_nfe.exception.RejeicaoSefazException;
import br.com.swconsultoria.nfe.schemas.TProtNFe;
import br.com.swconsultoria.nfe.util.XmlNfeUtil;
import br.com.swconsultoria.nfe.exception.NfeException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Map;
import java.time.Instant;

/** Orquestra geração, validação de schema, assinatura e transmissão conforme o ambiente configurado. */
@Service
public class ProcessadorSolicitacaoNfe {
    private static final Logger log = LoggerFactory.getLogger(ProcessadorSolicitacaoNfe.class);
    private final NfePayloadMapper mapper;
    private final JavaNfeConfiguracoesFactory configuracoes;
    private final PreparacaoFiscalService preparacao;
    private final PersistenciaNfeService persistencia;
    private final PublicadorResultadoNfe resultados;
    private final JavaNfeProperties propriedades;
    private final JavaNfeGateway javaNfe;
    private final XmlFiscalStorage storage;

    public ProcessadorSolicitacaoNfe(NfePayloadMapper mapper,
                                     JavaNfeConfiguracoesFactory configuracoes,
                                     PreparacaoFiscalService preparacao,
                                     PersistenciaNfeService persistencia,
                                     PublicadorResultadoNfe resultados,
                                     JavaNfeProperties propriedades,
                                     JavaNfeGateway javaNfe,
                                     XmlFiscalStorage storage) {
        this.mapper = mapper;
        this.configuracoes = configuracoes;
        this.preparacao = preparacao;
        this.persistencia = persistencia;
        this.resultados = resultados;
        this.propriedades = propriedades;
        this.javaNfe = javaNfe;
        this.storage = storage;
    }

    public void processar(Map<String, Object> mensagem, RegistroSolicitacao registro) {
        if (!registro.criada()) return;
        String solicitacaoId = String.valueOf(mensagem.get("solicitacaoId"));
        String correlationId = String.valueOf(mensagem.get("correlationId"));
        try {
            AmbienteFiscal ambiente = ambienteConfigurado();
            boolean transmissaoHabilitada = propriedades.isTransmissaoHabilitada();
            log.info("Iniciando NF-e; etapa=MAPEAMENTO, correlationId={}, solicitacaoId={}", correlationId, solicitacaoId);
            log.info("Validando dados NF-e para o ambiente fiscal configurado; correlationId={}, solicitacaoId={}",
                    correlationId, solicitacaoId);
            var envelope = mapper.mapear(mensagem);
            log.info("NF-e: dados validados e convertidos para o modelo Java_NFe; correlationId={}, solicitacaoId={}",
                    correlationId, solicitacaoId);
            log.info("NF-e: iniciando configuração fiscal e preparação do XML; ambiente={}, correlationId={}, solicitacaoId={}",
                    ambiente, correlationId, solicitacaoId);
            var configuracaoFiscal = configuracoes.criar();
            var assinatura = preparacao.preparar(registro.solicitacao().getId(), ambiente,
                    configuracaoFiscal, envelope);
            if (assinatura.isEmpty()) {
                log.warn("NF-e: processamento não iniciado porque a solicitação já está em andamento ou foi processada; correlationId={}, solicitacaoId={}",
                        correlationId, solicitacaoId);
                return;
            }
            XmlFiscalAssinado xml = assinatura.get();
            if (transmissaoHabilitada) {
                transmitirSefaz(registro.solicitacao().getId(), solicitacaoId,
                        correlationId, xml, configuracaoFiscal, ambiente);
                return;
            }
            persistencia.atualizarStatus(registro.solicitacao().getId(), StatusSolicitacao.CONCLUIDA,
                    "XML fiscal gerado, validado e assinado; não transmitido à SEFAZ (ambiente=" + ambiente.name() + ")");
            persistencia.registrarEvento(registro.solicitacao().getId(), xml.documentoId(),
                    "XML_ASSINADO_NAO_TRANSMITIDO", "XML_ASSINADO_NAO_TRANSMITIDO",
                    "XML validado e assinado no ambiente " + ambiente.name() + "; nenhuma chamada de transmissão foi executada",
                    Map.of("ambiente", ambiente.name()));
            resultados.publicar(solicitacaoId, correlationId, "PROCESSADO", "XML_ASSINADO_NAO_TRANSMITIDO",
                    "XML fiscal gerado, validado e assinado. Nada foi transmitido à SEFAZ (ambiente " + ambiente.name() + ").",
                    Map.of("xmlGeradoRef", xml.xmlGeradoRef(), "xmlAssinadoRef", xml.xmlAssinadoRef(),
                            "documentoId", xml.documentoId().toString(), "ambiente", ambiente.name(),
                            "xmlGerado", xml.xmlGerado(), "xmlAssinado", xml.xmlAssinado()));
            log.info("Preparação NF-e concluída sem transmissão; solicitacaoId={}, documentoId={}, ambiente={}",
                    solicitacaoId, xml.documentoId(), ambiente);
            log.info("NF-e: resultado PROCESSADO publicado; correlationId={}, solicitacaoId={}", correlationId, solicitacaoId);
        } catch (RuntimeException | NfeException e) {
            String motivo = motivoSeguro(e);
            persistencia.atualizarStatus(registro.solicitacao().getId(), StatusSolicitacao.FALHA, motivo);
            persistencia.registrarEvento(registro.solicitacao().getId(), null,
                    "ERRO_PROCESSAMENTO", "PREPARACAO_FISCAL", motivo, Map.of("etapa", "GERACAO_VALIDACAO_ASSINATURA"));
            resultados.publicar(solicitacaoId, correlationId, "ERRO", "FALHA_PREPARACAO_FISCAL", motivo);
            log.error("NF-e: processamento interrompido; etapa=MAPEAMENTO_CONFIGURACAO_GERACAO_VALIDACAO_ASSINATURA, correlationId={}, solicitacaoId={}, exception={}, motivo={}",
                    correlationId, solicitacaoId, e.getClass().getSimpleName(), motivo);
        }
    }

    private void transmitirSefaz(java.util.UUID solicitacaoInternaId, String solicitacaoId,
                                 String correlationId, XmlFiscalAssinado xml,
                                 br.com.swconsultoria.nfe.dom.ConfiguracoesNfe configuracaoFiscal,
                                 AmbienteFiscal ambiente)
            throws NfeException {
        log.info("NF-e: iniciando transmissão para SEFAZ; ambiente={}, correlationId={}, solicitacaoId={}",
                ambiente, correlationId, solicitacaoId);
        br.com.swconsultoria.nfe.schemas.TEnviNFe envelopeAssinado;
        try {
            envelopeAssinado = XmlNfeUtil.xmlToObject(xml.xmlAssinado(), br.com.swconsultoria.nfe.schemas.TEnviNFe.class);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Não foi possível ler o XML assinado para transmissão", e);
        }
        var retorno = javaNfe.transmitirEAguardar(configuracaoFiscal, envelopeAssinado);
        TProtNFe protocolo = retorno.protocolo();
        if (protocolo == null || protocolo.getInfProt() == null) {
            String motivo = motivoSefaz(retorno.motivo());
            String chaveAcesso = chaveAcessoDe(envelopeAssinado);
            persistencia.registrarLotePendente(solicitacaoInternaId, retorno.recibo(), chaveAcesso,
                    "Lote recebido pela SEFAZ; aguardando consulta periódica do recibo");
            persistencia.registrarEvento(solicitacaoInternaId, xml.documentoId(), "LOTE_RECEBIDO_SEFAZ",
                    retorno.codigo(), motivo, Map.of("ambiente", ambiente.name(),
                            "recibo", retorno.recibo() == null ? "" : retorno.recibo(),
                            "chaveAcesso", chaveAcesso == null ? "" : chaveAcesso));
            resultados.publicar(solicitacaoId, correlationId, "EM_PROCESSAMENTO", retorno.codigo(),
                    "Lote recebido pela SEFAZ no ambiente " + ambiente.name() + "; " + motivo,
                    Map.of("documentoId", xml.documentoId().toString(), "ambiente", ambiente.name(),
                            "chaveAcesso", chaveAcesso == null ? "" : chaveAcesso));
            log.info("SEFAZ: lote ainda sem protocolo; codigo={}, correlationId={}, solicitacaoId={}",
                    retorno.codigo(), correlationId, solicitacaoId);
            return;
        }

        var inf = protocolo.getInfProt();
        boolean autorizado = "100".equals(inf.getCStat()) || "150".equals(inf.getCStat());
        String status = autorizado ? "AUTORIZADO" : "REJEITADO";
        StatusDocumento statusDocumento = autorizado ? StatusDocumento.AUTORIZADO : StatusDocumento.REJEITADO;
        String motivo = motivoSefaz(inf.getXMotivo());
        RejeicaoSefazException diagnostico = autorizado ? null
                : CatalogoRejeicoesSefaz.criar(inf.getCStat(), motivo);
        if (diagnostico != null) {
            log.error("SEFAZ: NF-e rejeitada; codigoErro={}, nomeErro={}, descricaoErro={}, motivoSefaz={}, correlationId={}, solicitacaoId={}",
                    diagnostico.getCodigo(), diagnostico.getNomeErro(), diagnostico.getDescricao(), motivo,
                    correlationId, solicitacaoId);
        }
        String xmlAutorizadoRef = null;
        String xmlProc = null;
        if (autorizado) {
            try {
                xmlProc = XmlNfeUtil.criaNfeProc(envelopeAssinado, protocolo);
                xmlAutorizadoRef = storage.armazenar(ambiente, Instant.now(),
                        xml.documentoId(), TipoXmlFiscal.AUTORIZADO, xmlProc);
            } catch (Exception e) {
                throw new IllegalStateException("Autorização recebida, mas não foi possível armazenar o XML de retorno", e);
            }
        }
        persistencia.registrarRetornoSefaz(xml.documentoId(), statusDocumento,
                inf.getChNFe(), inf.getNProt(), xmlAutorizadoRef);
        persistencia.atualizarStatus(solicitacaoInternaId, StatusSolicitacao.CONCLUIDA, motivo);
        persistencia.registrarEvento(solicitacaoInternaId, xml.documentoId(),
                autorizado ? "NFE_AUTORIZADA_SEFAZ" : "NFE_REJEITADA_SEFAZ",
                inf.getCStat(), motivo, Map.of("ambiente", ambiente.name()));
        Map<String, Object> detalhesResultado = new java.util.LinkedHashMap<>();
        detalhesResultado.put("documentoId", xml.documentoId().toString());
        detalhesResultado.put("chaveAcesso", inf.getChNFe() == null ? "" : inf.getChNFe());
        detalhesResultado.put("protocolo", inf.getNProt() == null ? "" : inf.getNProt());
        detalhesResultado.put("ambiente", ambiente.name());
        detalhesResultado.put("xmlGerado", xml.xmlGerado());
        detalhesResultado.put("xmlAssinado", xml.xmlAssinado());
        if (xmlProc != null) detalhesResultado.put("xmlAutorizado", xmlProc);
        if (diagnostico != null) {
            detalhesResultado.put("nomeErro", diagnostico.getNomeErro());
            detalhesResultado.put("descricaoErro", diagnostico.getDescricao());
        }
        resultados.publicar(solicitacaoId, correlationId, status, inf.getCStat(), motivo, detalhesResultado);
        log.info("SEFAZ: retorno fiscal processado; status={}, codigo={}, documentoId={}, correlationId={}",
                status, inf.getCStat(), xml.documentoId(), correlationId);
    }

    private AmbienteFiscal ambienteConfigurado() {
        String valor = propriedades.getAmbiente();
        if (valor == null || valor.isBlank()) return AmbienteFiscal.HOMOLOGACAO;
        try {
            return AmbienteFiscal.valueOf(valor.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("ergon.nfe.ambiente deve ser HOMOLOGACAO ou PRODUCAO");
        }
    }

    private String motivoSefaz(String motivo) {
        if (motivo == null || motivo.isBlank()) return "SEFAZ não informou o motivo";
        String limpo = motivo.replaceAll("[\\r\\n\\t]", " ")
                .replaceAll("(?<!\\d)(?:\\d[ .()/-]?){10,15}(?!\\d)", "[DADO_NUMERICO]")
                .replaceAll("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[EMAIL]");
        return limpo.length() > 300 ? limpo.substring(0, 300) : limpo;
    }

    private String chaveAcessoDe(br.com.swconsultoria.nfe.schemas.TEnviNFe envelope) {
        try {
            if (envelope.getNFe() == null || envelope.getNFe().isEmpty()) return null;
            String id = envelope.getNFe().get(0).getInfNFe().getId();
            if (id == null) return null;
            String digitos = id.replaceAll("\\D", "");
            return digitos.length() == 44 ? digitos : null;
        } catch (RuntimeException e) {
            log.warn("NF-e: não foi possível obter a chave de acesso do envelope para retomada");
            return null;
        }
    }

    private String motivoSeguro(Exception e) {
        String mensagem = e.getMessage();
        if (mensagem == null || mensagem.isBlank()) return "Falha na geração, validação ou assinatura do XML fiscal";
        // O mapper produz mensagens operacionais. Erros da biblioteca permanecem sanitizados.
        if (e instanceof IllegalArgumentException || e instanceof IllegalStateException) {
            String limpa = mensagem.replaceAll("[\\r\\n\\t]", " ");
            return limpa.length() > 300 ? limpa.substring(0, 300) : limpa;
        }
        return "Falha técnica na geração, validação ou assinatura do XML fiscal";
    }
}
