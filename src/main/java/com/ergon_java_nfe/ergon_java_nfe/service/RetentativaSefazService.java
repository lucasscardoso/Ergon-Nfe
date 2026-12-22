package com.ergon_java_nfe.ergon_java_nfe.service;

import br.com.swconsultoria.nfe.dom.ConfiguracoesNfe;
import br.com.swconsultoria.nfe.exception.NfeException;
import br.com.swconsultoria.nfe.schemas.TEnviNFe;
import br.com.swconsultoria.nfe.schemas.TProtNFe;
import br.com.swconsultoria.nfe.util.XmlNfeUtil;
import com.ergon_java_nfe.ergon_java_nfe.exception.CatalogoRejeicoesSefaz;
import com.ergon_java_nfe.ergon_java_nfe.exception.RejeicaoSefazException;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeConfiguracoesFactory;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway.ResultadoTransmissao;
import com.ergon_java_nfe.ergon_java_nfe.model.Documento;
import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusDocumento;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.repository.DocumentoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.SolicitacaoRepository;
import com.ergon_java_nfe.ergon_java_nfe.storage.TipoXmlFiscal;
import com.ergon_java_nfe.ergon_java_nfe.storage.XmlFiscalStorage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Retoma, pela consulta do recibo/chave, lotes que a SEFAZ recebeu sem devolver
 * o protocolo dentro da consulta inicial. O mesmo XML não é transmitido de novo.
 */
@Service
public class RetentativaSefazService {
    private static final Logger log = LoggerFactory.getLogger(RetentativaSefazService.class);
    public static final String MENSAGEM_SEFAZ_INDISPONIVEL =
            "Serviço da SEFAZ indisponível: não foi possível confirmar a autorização da NF-e dentro de 24 horas. "
                    + "Verifique a situação da chave de acesso antes de emitir novamente.";

    private final SolicitacaoRepository solicitacoes;
    private final DocumentoRepository documentos;
    private final PersistenciaNfeService persistencia;
    private final PublicadorResultadoNfe resultados;
    private final JavaNfeGateway javaNfe;
    private final JavaNfeConfiguracoesFactory configuracoes;
    private final JavaNfeProperties propriedades;
    private final XmlFiscalStorage storage;
    private final long intervaloRetentativaMs;
    private final long limiteHoras;

    public RetentativaSefazService(SolicitacaoRepository solicitacoes,
                                   DocumentoRepository documentos,
                                   PersistenciaNfeService persistencia,
                                   PublicadorResultadoNfe resultados,
                                   JavaNfeGateway javaNfe,
                                   JavaNfeConfiguracoesFactory configuracoes,
                                   JavaNfeProperties propriedades,
                                   XmlFiscalStorage storage,
                                   @Value("${ergon.nfe.retentativa.intervalo-ms:1800000}") long intervaloRetentativaMs,
                                   @Value("${ergon.nfe.retentativa.limite-horas:24}") long limiteHoras) {
        if (intervaloRetentativaMs < 60_000) {
            throw new IllegalArgumentException("O intervalo de retentativa deve ser de pelo menos 60 segundos");
        }
        if (limiteHoras < 1) {
            throw new IllegalArgumentException("O limite de retentativa deve ser de pelo menos 1 hora");
        }
        this.solicitacoes = solicitacoes;
        this.documentos = documentos;
        this.persistencia = persistencia;
        this.resultados = resultados;
        this.javaNfe = javaNfe;
        this.configuracoes = configuracoes;
        this.propriedades = propriedades;
        this.storage = storage;
        this.intervaloRetentativaMs = intervaloRetentativaMs;
        this.limiteHoras = limiteHoras;
    }

    @Scheduled(fixedDelayString = "${ergon.nfe.retentativa.verificacao-ms:60000}")
    public void verificarRetentativas() {
        if (!propriedades.isTransmissaoHabilitada()) return;
        Instant agora = Instant.now();
        for (Solicitacao solicitacao : solicitacoes.buscarRetentativasVencidas(agora)) {
            try {
                processar(solicitacao, agora);
            } catch (RuntimeException e) {
                log.error("NF-e: falha na retomada do lote; solicitacaoId={}, exception={}",
                        solicitacao.getId(), e.getClass().getSimpleName());
                try {
                    persistencia.agendarRetentativa(solicitacao.getId(), agora.plusMillis(intervaloRetentativaMs));
                } catch (RuntimeException agendamento) {
                    log.error("NF-e: não foi possível reagendar a retomada; solicitacaoId={}, exception={}",
                            solicitacao.getId(), agendamento.getClass().getSimpleName());
                }
            }
        }
    }

    /** Visível para teste unitário; a chamada normal é feita por verificarRetentativas(). */
    void processar(Solicitacao solicitacao, Instant agora) {
        if (solicitacao.getCriadoEm() != null
                && agora.isAfter(solicitacao.getCriadoEm().plus(limiteHoras, ChronoUnit.HOURS))) {
            finalizarIndisponivel(solicitacao, agora);
            return;
        }
        try {
            ConfiguracoesNfe configuracao = configuracoes.criar();
            ResultadoTransmissao retorno = null;
            if (solicitacao.getRecibo() != null && !solicitacao.getRecibo().isBlank()) {
                retorno = javaNfe.consultarRecibo(configuracao, solicitacao.getRecibo());
            }
            if (retorno != null && retorno.protocolo() != null) {
                aplicarProtocolo(solicitacao, retorno.protocolo());
                return;
            }
            // Se o recibo expirou/não foi encontrado, a chave de acesso permite
            // verificar a situação da NF-e sem criar um novo envio.
            if ((retorno == null || !"105".equals(retorno.codigo()))
                    && solicitacao.getChaveAcesso() != null && !solicitacao.getChaveAcesso().isBlank()) {
                var situacao = javaNfe.consultarSituacao(configuracao, solicitacao.getChaveAcesso());
                if (situacao != null && situacao.getProtNFe() != null) {
                    aplicarProtocolo(solicitacao, situacao.getProtNFe());
                    return;
                }
            }
            agendarNovaConsulta(solicitacao, agora, retorno == null ? "SEM_RETORNO" : retorno.codigo());
        } catch (Exception e) {
            log.warn("NF-e: consulta da SEFAZ ainda indisponível; solicitacaoId={}, exception={}",
                    solicitacao.getId(), e.getClass().getSimpleName());
            agendarNovaConsulta(solicitacao, agora, "SEFAZ_INDISPONIVEL");
        }
    }

    private void agendarNovaConsulta(Solicitacao solicitacao, Instant agora, String codigo) {
        Instant proxima = agora.plusMillis(intervaloRetentativaMs);
        persistencia.agendarRetentativa(solicitacao.getId(), proxima);
        persistencia.registrarEvento(solicitacao.getId(), null, "CONSULTA_RECIBO_PENDENTE",
                codigo, "A SEFAZ ainda não retornou o protocolo; nova consulta agendada.",
                Map.of("proximaConsultaEm", proxima.toString(), "tentativas", solicitacao.getTentativas()));
        log.info("NF-e: lote ainda sem protocolo; nova consulta agendada; solicitacaoId={}, proxima={}",
                solicitacao.getId(), proxima);
    }

    private void finalizarIndisponivel(Solicitacao solicitacao, Instant agora) {
        Map<String, Object> detalhes = new LinkedHashMap<>();
        detalhes.put("ambiente", propriedades.getAmbiente() == null ? "" : propriedades.getAmbiente());
        detalhes.put("chaveAcesso", solicitacao.getChaveAcesso() == null ? "" : solicitacao.getChaveAcesso());
        detalhes.put("tentativas", solicitacao.getTentativas());
        resultados.publicar(solicitacao.getIdempotencyKey(), solicitacao.getCorrelationId(),
                "ERRO", "SEFAZ_INDISPONIVEL", MENSAGEM_SEFAZ_INDISPONIVEL, detalhes);
        persistencia.encerrarSemConfirmacao(solicitacao.getId(), MENSAGEM_SEFAZ_INDISPONIVEL);
        persistencia.registrarEvento(solicitacao.getId(), null, "ERRO_PROCESSAMENTO",
                "SEFAZ_INDISPONIVEL", MENSAGEM_SEFAZ_INDISPONIVEL,
                Map.of("etapa", "CONSULTA_RECIBO", "tentativas", solicitacao.getTentativas()));
        log.error("NF-e: encerrada como erro após {} horas sem confirmação da SEFAZ; solicitacaoId={}, agora={}",
                limiteHoras, solicitacao.getId(), agora);
    }

    private void aplicarProtocolo(Solicitacao solicitacao, TProtNFe protocolo) throws Exception {
        var inf = protocolo.getInfProt();
        if (inf == null) throw new IllegalStateException("Protocolo da SEFAZ sem infProt");
        Documento documento = documentos.findBySolicitacaoId(solicitacao.getId())
                .orElseThrow(() -> new IllegalStateException("Documento fiscal da solicitação não encontrado"));
        if (documento.getXmlAssinadoPath() == null) {
            throw new IllegalStateException("XML assinado não localizado para a retomada");
        }
        String xmlAssinado = storage.ler(documento.getXmlAssinadoPath());
        String xmlGerado = documento.getXmlGeradoPath() == null ? xmlAssinado
                : storage.ler(documento.getXmlGeradoPath());
        TEnviNFe envelope = XmlNfeUtil.xmlToObject(xmlAssinado, TEnviNFe.class);
        boolean autorizado = "100".equals(inf.getCStat()) || "150".equals(inf.getCStat());
        String status = autorizado ? "AUTORIZADO" : "REJEITADO";
        StatusDocumento statusDocumento = autorizado ? StatusDocumento.AUTORIZADO : StatusDocumento.REJEITADO;
        String motivo = motivoSefaz(inf.getXMotivo());
        RejeicaoSefazException diagnostico = autorizado ? null
                : CatalogoRejeicoesSefaz.criar(inf.getCStat(), motivo);
        String xmlAutorizadoRef = null;
        String xmlProc = null;
        if (autorizado) {
            xmlProc = XmlNfeUtil.criaNfeProc(envelope, protocolo);
            xmlAutorizadoRef = storage.armazenar(documento.getAmbiente(), Instant.now(),
                    documento.getId(), TipoXmlFiscal.AUTORIZADO, xmlProc);
        }
        Map<String, Object> detalhes = new LinkedHashMap<>();
        detalhes.put("documentoId", documento.getId().toString());
        detalhes.put("chaveAcesso", inf.getChNFe() == null ? "" : inf.getChNFe());
        detalhes.put("protocolo", inf.getNProt() == null ? "" : inf.getNProt());
        detalhes.put("ambiente", documento.getAmbiente().name());
        detalhes.put("xmlGerado", xmlGerado);
        detalhes.put("xmlAssinado", xmlAssinado);
        if (xmlProc != null) detalhes.put("xmlAutorizado", xmlProc);
        if (diagnostico != null) {
            detalhes.put("nomeErro", diagnostico.getNomeErro());
            detalhes.put("descricaoErro", diagnostico.getDescricao());
        }
        resultados.publicar(solicitacao.getIdempotencyKey(), solicitacao.getCorrelationId(),
                status, inf.getCStat(), motivo, detalhes);
        persistencia.registrarRetornoSefaz(documento.getId(), statusDocumento,
                inf.getChNFe(), inf.getNProt(), xmlAutorizadoRef);
        persistencia.atualizarStatus(solicitacao.getId(), StatusSolicitacao.CONCLUIDA, motivo);
        persistencia.registrarEvento(solicitacao.getId(), documento.getId(),
                autorizado ? "NFE_AUTORIZADA_SEFAZ" : "NFE_REJEITADA_SEFAZ",
                inf.getCStat(), motivo, Map.of("ambiente", documento.getAmbiente().name()));
        log.info("SEFAZ: resultado obtido na retomada; status={}, codigo={}, solicitacaoId={}",
                status, inf.getCStat(), solicitacao.getId());
    }

    private String motivoSefaz(String motivo) {
        if (motivo == null || motivo.isBlank()) return "SEFAZ não informou o motivo";
        String limpo = motivo.replaceAll("[\\r\\n\\t]", " ")
                .replaceAll("(?<!\\d)(?:\\d[ .()/-]?){10,15}(?!\\d)", "[DADO_NUMERICO]")
                .replaceAll("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", "[EMAIL]");
        return limpo.length() > 300 ? limpo.substring(0, 300) : limpo;
    }
}
