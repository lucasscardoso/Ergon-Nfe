package com.ergon_java_nfe.ergon_java_nfe.service;

import com.ergon_java_nfe.ergon_java_nfe.model.Evento;
import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.repository.EventoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.SolicitacaoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RecuperacaoSolicitacaoServiceTest {

    @Mock SolicitacaoRepository solicitacoes;
    @Mock EventoRepository eventos;

    private RecuperacaoSolicitacaoService service;

    @BeforeEach
    void configurar() {
        service = new RecuperacaoSolicitacaoService(solicitacoes, eventos, 3_600_000);
    }

    @Test
    void marcaAbandonadaComoAguardandoERegistraEvento() {
        Solicitacao solicitacao = new Solicitacao();
        solicitacao.setId(UUID.randomUUID());
        solicitacao.setStatus(StatusSolicitacao.PROCESSANDO);
        when(solicitacoes.buscarProcessamentosAbandonadosParaAtualizacao(any()))
                .thenReturn(List.of(solicitacao));

        service.recuperarAbandonadas();

        assertEquals(StatusSolicitacao.AGUARDANDO_REPROCESSAMENTO, solicitacao.getStatus());
        assertEquals("Processamento interrompido; solicitação aguarda reprocessamento controlado",
                solicitacao.getErro());
        assertNotNull(solicitacao.getProximaRetentativaEm());
        ArgumentCaptor<Evento> evento = ArgumentCaptor.forClass(Evento.class);
        verify(eventos).save(evento.capture());
        assertEquals("SOLICITACAO_RECUPERADA", evento.getValue().getTipo());
        assertEquals("PROCESSANDO", evento.getValue().getDados().get("statusAnterior"));
        assertEquals("AGUARDANDO_REPROCESSAMENTO", evento.getValue().getDados().get("statusNovo"));
    }

    @Test
    void semSolicitacoesAbandonadasNaoRegistraEvento() {
        when(solicitacoes.buscarProcessamentosAbandonadosParaAtualizacao(any()))
                .thenReturn(List.of());

        service.recuperarAbandonadas();

        verifyNoInteractions(eventos);
    }
}
