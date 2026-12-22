package com.ergon_java_nfe.ergon_java_nfe.service;

import br.com.swconsultoria.nfe.dom.ConfiguracoesNfe;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeConfiguracoesFactory;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway;
import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.repository.DocumentoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.SolicitacaoRepository;
import com.ergon_java_nfe.ergon_java_nfe.storage.XmlFiscalStorage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class RetentativaSefazServiceTest {

    @Mock SolicitacaoRepository solicitacoes;
    @Mock DocumentoRepository documentos;
    @Mock PersistenciaNfeService persistencia;
    @Mock PublicadorResultadoNfe resultados;
    @Mock JavaNfeGateway javaNfe;
    @Mock JavaNfeConfiguracoesFactory configuracoes;
    @Mock XmlFiscalStorage storage;

    private JavaNfeProperties propriedades;
    private RetentativaSefazService service;
    private ConfiguracoesNfe configuracaoMock;

    @BeforeEach
    void configurar() throws Exception {
        propriedades = new JavaNfeProperties();
        propriedades.setAmbiente("PRODUCAO");
        propriedades.setProducaoHabilitada(true);
        configuracaoMock = mock(ConfiguracoesNfe.class);
        org.mockito.Mockito.lenient().when(configuracoes.criar()).thenReturn(configuracaoMock);
        service = new RetentativaSefazService(solicitacoes, documentos, persistencia, resultados,
                javaNfe, configuracoes, propriedades, storage, 1_800_000L, 24L);
    }

    private Solicitacao aguardando(Instant criadoEm, String recibo) {
        Solicitacao s = new Solicitacao();
        s.setId(UUID.randomUUID());
        s.setIdempotencyKey("backend-solicitacao-1");
        s.setCorrelationId("correlation-1");
        s.setTentativas(1);
        ReflectionTestUtils.setField(s, "criadoEm", criadoEm);
        s.registrarLotePendente(recibo,
                "35261258488593000167550010000010181779140548", "Lote recebido pela SEFAZ");
        s.atualizarStatus(StatusSolicitacao.AGUARDANDO_REPROCESSAMENTO,
                "Processamento interrompido; solicitação aguarda reprocessamento controlado");
        return s;
    }

    @Test
    void loteAindaEmProcessamentoAgendaNovaConsultaEmTrintaMinutos() throws Exception {
        Solicitacao solicitacao = aguardando(Instant.now().minus(Duration.ofMinutes(65)), "REC123");
        when(solicitacoes.buscarRetentativasVencidas(any())).thenReturn(List.of(solicitacao));
        when(javaNfe.consultarRecibo(configuracaoMock, "REC123"))
                .thenReturn(new JavaNfeGateway.ResultadoTransmissao("105", "Lote em processamento", null, "REC123"));

        service.verificarRetentativas();

        ArgumentCaptor<Instant> proxima = ArgumentCaptor.forClass(Instant.class);
        verify(persistencia).agendarRetentativa(eq(solicitacao.getId()), proxima.capture());
        assertTrue(proxima.getValue().isAfter(Instant.now().plus(Duration.ofMinutes(29))));
        assertTrue(proxima.getValue().isBefore(Instant.now().plus(Duration.ofMinutes(31))));
        verify(persistencia).registrarEvento(eq(solicitacao.getId()), isNull(),
                eq("CONSULTA_RECIBO_PENDENTE"), eq("105"), anyString(), anyMap());
        verify(javaNfe, never()).consultarSituacao(any(), anyString());
        verify(javaNfe, never()).transmitirEAguardar(any(), any());
    }

    @Test
    void semReciboConsultaPelaChaveDeAcesso() throws Exception {
        Solicitacao solicitacao = aguardando(Instant.now().minus(Duration.ofMinutes(65)), null);
        when(solicitacoes.buscarRetentativasVencidas(any())).thenReturn(List.of(solicitacao));
        when(javaNfe.consultarSituacao(configuracaoMock, solicitacao.getChaveAcesso())).thenReturn(null);

        service.verificarRetentativas();

        verify(javaNfe).consultarSituacao(configuracaoMock, solicitacao.getChaveAcesso());
        verify(persistencia).agendarRetentativa(eq(solicitacao.getId()), any(Instant.class));
    }

    @Test
    void aposVinteQuatroHorasEncerraComoServicoIndisponivelSemCancelarNaSefaz() throws Exception {
        Solicitacao solicitacao = aguardando(Instant.now().minus(Duration.ofHours(25)), "REC123");
        when(solicitacoes.buscarRetentativasVencidas(any())).thenReturn(List.of(solicitacao));

        service.verificarRetentativas();

        verify(persistencia).encerrarSemConfirmacao(eq(solicitacao.getId()),
                eq(RetentativaSefazService.MENSAGEM_SEFAZ_INDISPONIVEL));
        verify(persistencia).registrarEvento(eq(solicitacao.getId()), isNull(),
                eq("ERRO_PROCESSAMENTO"), eq("SEFAZ_INDISPONIVEL"),
                eq(RetentativaSefazService.MENSAGEM_SEFAZ_INDISPONIVEL), anyMap());
        verify(resultados).publicar(eq("backend-solicitacao-1"), eq("correlation-1"),
                eq("ERRO"), eq("SEFAZ_INDISPONIVEL"),
                eq(RetentativaSefazService.MENSAGEM_SEFAZ_INDISPONIVEL), anyMap());
        verifyNoInteractions(javaNfe, configuracoes);
        verify(javaNfe, never()).transmitirEAguardar(any(), any());
    }
}
