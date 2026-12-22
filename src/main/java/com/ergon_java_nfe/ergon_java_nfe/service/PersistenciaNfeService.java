package com.ergon_java_nfe.ergon_java_nfe.service;

import com.ergon_java_nfe.ergon_java_nfe.exception.SolicitacaoNaoEncontradaException;
import com.ergon_java_nfe.ergon_java_nfe.model.AmbienteFiscal;
import com.ergon_java_nfe.ergon_java_nfe.model.Documento;
import com.ergon_java_nfe.ergon_java_nfe.model.Evento;
import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusDocumento;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.repository.DocumentoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.EventoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.SolicitacaoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class PersistenciaNfeService {

    private final SolicitacaoRepository solicitacoes;
    private final DocumentoRepository documentos;
    private final EventoRepository eventos;
    private final ObjectMapper objectMapper;

    public PersistenciaNfeService(SolicitacaoRepository solicitacoes,
                                  DocumentoRepository documentos,
                                  EventoRepository eventos,
                                  ObjectMapper objectMapper) {
        this.solicitacoes = solicitacoes;
        this.documentos = documentos;
        this.eventos = eventos;
        this.objectMapper = objectMapper;
    }

    /**
     * Registra o JSON completo em uma única operação atômica. A constraint única
     * do PostgreSQL é a autoridade para concorrência entre réplicas/consumidores.
     */
    @Transactional
    public RegistroSolicitacao receber(String solicitacaoId, String correlationId,
                                       Map<String, Object> payloadCompleto) {
        validarIdentificadores(solicitacaoId, correlationId);
        if (payloadCompleto == null || payloadCompleto.isEmpty()) {
            throw new IllegalArgumentException("O payload completo é obrigatório");
        }

        String payloadJson = objectMapper.writeValueAsString(payloadCompleto);
        UUID id = UUID.randomUUID();
        int inseridas = solicitacoes.inserirSeIdempotencyKeyNova(
                id, correlationId, solicitacaoId, payloadJson);

        Solicitacao solicitacao = solicitacoes.findByIdempotencyKey(solicitacaoId)
                .orElseThrow(() -> new IllegalStateException(
                        "A solicitação persistida não foi encontrada após a gravação"));

        if (inseridas == 1) {
            eventos.save(new Evento(solicitacao.getId(), null, "SOLICITACAO_RECEBIDA",
                    null, "Solicitação recebida e persistida", null));
        }
        return new RegistroSolicitacao(solicitacao, inseridas == 1);
    }

    @Transactional
    public Solicitacao atualizarStatus(UUID solicitacaoInternaId,
                                      StatusSolicitacao status, String erro) {
        Solicitacao solicitacao = solicitacoes.findByIdForUpdate(solicitacaoInternaId)
                .orElseThrow(() -> new SolicitacaoNaoEncontradaException(solicitacaoInternaId));
        solicitacao.atualizarStatus(status, erro);
        return solicitacao;
    }

    @Transactional
    public Solicitacao registrarLotePendente(UUID solicitacaoInternaId, String recibo,
                                             String chaveAcesso, String erro) {
        Solicitacao solicitacao = solicitacoes.findByIdForUpdate(solicitacaoInternaId)
                .orElseThrow(() -> new SolicitacaoNaoEncontradaException(solicitacaoInternaId));
        solicitacao.registrarLotePendente(recibo, chaveAcesso, erro);
        return solicitacao;
    }

    @Transactional
    public Solicitacao agendarRetentativa(UUID solicitacaoInternaId, Instant proximaRetentativaEm) {
        Solicitacao solicitacao = solicitacoes.findByIdForUpdate(solicitacaoInternaId)
                .orElseThrow(() -> new SolicitacaoNaoEncontradaException(solicitacaoInternaId));
        solicitacao.agendarRetentativa(proximaRetentativaEm);
        return solicitacao;
    }

    @Transactional
    public Solicitacao encerrarSemConfirmacao(UUID solicitacaoInternaId, String erro) {
        Solicitacao solicitacao = solicitacoes.findByIdForUpdate(solicitacaoInternaId)
                .orElseThrow(() -> new SolicitacaoNaoEncontradaException(solicitacaoInternaId));
        solicitacao.atualizarStatus(StatusSolicitacao.FALHA, erro);
        solicitacao.limparAgendamentoRetentativa();
        return solicitacao;
    }

    @Transactional
    public Solicitacao iniciarTentativa(UUID solicitacaoInternaId) {
        Solicitacao solicitacao = solicitacoes.findByIdForUpdate(solicitacaoInternaId)
                .orElseThrow(() -> new SolicitacaoNaoEncontradaException(solicitacaoInternaId));
        solicitacao.registrarTentativa(StatusSolicitacao.PROCESSANDO, null);
        eventos.save(new Evento(solicitacao.getId(), null, "REPROCESSAMENTO_INICIADO",
                null, "Nova tentativa de processamento iniciada", null));
        return solicitacao;
    }

    @Transactional
    public Documento criarDocumento(UUID solicitacaoInternaId, AmbienteFiscal ambiente) {
        // Serializa a criação por solicitação; a UNIQUE da V1 segue sendo a
        // proteção final caso haja outro nó ou outro caminho de escrita.
        solicitacoes.findByIdForUpdate(solicitacaoInternaId)
                .orElseThrow(() -> new SolicitacaoNaoEncontradaException(solicitacaoInternaId));
        return documentos.findBySolicitacaoId(solicitacaoInternaId)
                .orElseGet(() -> documentos.save(new Documento(
                        solicitacaoInternaId, ambiente, StatusDocumento.RASCUNHO)));
    }

    @Transactional
    public DocumentoEmProcessamento tentarIniciarProcessamento(UUID solicitacaoInternaId,
                                                                AmbienteFiscal ambiente) {
        Solicitacao solicitacao = solicitacoes.findByIdForUpdate(solicitacaoInternaId)
                .orElseThrow(() -> new SolicitacaoNaoEncontradaException(solicitacaoInternaId));
        if (solicitacao.getStatus() != StatusSolicitacao.RECEBIDA
                && solicitacao.getStatus() != StatusSolicitacao.AGUARDANDO_REPROCESSAMENTO) {
            return new DocumentoEmProcessamento(
                    documentos.findBySolicitacaoId(solicitacaoInternaId).orElse(null), false);
        }

        boolean reprocessamento = solicitacao.getStatus() == StatusSolicitacao.AGUARDANDO_REPROCESSAMENTO;
        solicitacao.registrarTentativa(StatusSolicitacao.PROCESSANDO, null);
        Documento documento = documentos.findBySolicitacaoId(solicitacaoInternaId)
                .orElseGet(() -> documentos.save(new Documento(
                        solicitacaoInternaId, ambiente, StatusDocumento.RASCUNHO)));
        eventos.save(new Evento(solicitacao.getId(), documento.getId(),
                reprocessamento ? "REPROCESSAMENTO_INICIADO" : "PROCESSAMENTO_INICIADO",
                null, reprocessamento ? "Reprocessamento iniciado" : "Processamento fiscal iniciado", null));
        return new DocumentoEmProcessamento(documento, true);
    }

    @Transactional
    public Documento atualizarStatusDocumento(UUID documentoId, StatusDocumento status) {
        Documento documento = documentos.findByIdForUpdate(documentoId)
                .orElseThrow(() -> new IllegalArgumentException("Documento fiscal não encontrado"));
        documento.setStatus(status);
        return documento;
    }

    @Transactional
    public Documento registrarRetornoSefaz(UUID documentoId, StatusDocumento status,
                                           String chaveAcesso, String protocolo,
                                           String xmlAutorizadoPath) {
        Documento documento = documentos.findByIdForUpdate(documentoId)
                .orElseThrow(() -> new IllegalArgumentException("Documento fiscal não encontrado"));
        documento.setStatus(status);
        if (chaveAcesso != null && !chaveAcesso.isBlank()) documento.setChaveAcesso(chaveAcesso);
        if (protocolo != null && !protocolo.isBlank()) documento.setProtocolo(protocolo);
        if (xmlAutorizadoPath != null && !xmlAutorizadoPath.isBlank()) {
            documento.setXmlAutorizadoPath(xmlAutorizadoPath);
        }
        return documento;
    }

    @Transactional
    public Documento registrarCaminhosXml(UUID documentoId, String xmlGeradoPath,
                                          String xmlAssinadoPath) {
        Documento documento = documentos.findByIdForUpdate(documentoId)
                .orElseThrow(() -> new IllegalArgumentException("Documento fiscal não encontrado"));
        documento.setXmlGeradoPath(xmlGeradoPath);
        documento.setXmlAssinadoPath(xmlAssinadoPath);
        return documento;
    }

    @Transactional
    public Evento registrarEvento(UUID solicitacaoInternaId, UUID documentoId,
                                  String tipo, String codigo, String descricao,
                                  Map<String, Object> dados) {
        if (!solicitacoes.existsById(solicitacaoInternaId)) {
            throw new SolicitacaoNaoEncontradaException(solicitacaoInternaId);
        }
        return eventos.save(new Evento(solicitacaoInternaId, documentoId,
                tipo, codigo, descricao, dados));
    }

    private void validarIdentificadores(String solicitacaoId, String correlationId) {
        if (solicitacaoId == null || solicitacaoId.isBlank() || solicitacaoId.length() > 150) {
            throw new IllegalArgumentException("solicitacaoId é obrigatório e deve ter até 150 caracteres");
        }
        if (correlationId == null || correlationId.isBlank() || correlationId.length() > 100) {
            throw new IllegalArgumentException("correlationId é obrigatório e deve ter até 100 caracteres");
        }
    }
}
