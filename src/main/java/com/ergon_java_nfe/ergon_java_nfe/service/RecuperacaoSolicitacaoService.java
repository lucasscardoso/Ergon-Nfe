package com.ergon_java_nfe.ergon_java_nfe.service;

import com.ergon_java_nfe.ergon_java_nfe.model.Evento;
import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.repository.EventoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.SolicitacaoRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;

/** Marks stale processing records for controlled operational recovery. */
@Service
public class RecuperacaoSolicitacaoService {

    private static final Logger log = LoggerFactory.getLogger(RecuperacaoSolicitacaoService.class);
    private final SolicitacaoRepository solicitacoes;
    private final EventoRepository eventos;
    private final long tempoLimiteMs;

    public RecuperacaoSolicitacaoService(
            SolicitacaoRepository solicitacoes,
            EventoRepository eventos,
            @Value("${ergon.nfe.recuperacao.tempo-limite-ms:3600000}") long tempoLimiteMs) {
        if (tempoLimiteMs < 60000) {
            throw new IllegalArgumentException("O tempo limite de recuperação deve ser de pelo menos 60 segundos");
        }
        this.solicitacoes = solicitacoes;
        this.eventos = eventos;
        this.tempoLimiteMs = tempoLimiteMs;
    }

    @Scheduled(fixedDelayString = "${ergon.nfe.recuperacao.intervalo-ms:60000}")
    @Transactional
    public void recuperarAbandonadas() {
        Instant limite = Instant.now().minusMillis(tempoLimiteMs);
        var abandonadas = solicitacoes.buscarProcessamentosAbandonadosParaAtualizacao(limite);

        for (Solicitacao solicitacao : abandonadas) {
            solicitacao.atualizarStatus(StatusSolicitacao.AGUARDANDO_REPROCESSAMENTO,
                    "Processamento interrompido; solicitação aguarda reprocessamento controlado");
            solicitacao.definirProximaRetentativa(Instant.now());
            eventos.save(new Evento(solicitacao.getId(), null,
                    "SOLICITACAO_RECUPERADA", null,
                    "Solicitação abandonada marcada para reprocessamento controlado",
                    Map.of("statusAnterior", StatusSolicitacao.PROCESSANDO.name(),
                            "statusNovo", StatusSolicitacao.AGUARDANDO_REPROCESSAMENTO.name())));
        }

        if (!abandonadas.isEmpty()) {
            log.warn("Solicitações abandonadas marcadas para recuperação; quantidade={}", abandonadas.size());
        }
    }
}
