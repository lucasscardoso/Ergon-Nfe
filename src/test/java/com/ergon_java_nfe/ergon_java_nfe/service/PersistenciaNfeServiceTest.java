package com.ergon_java_nfe.ergon_java_nfe.service;

import com.ergon_java_nfe.ergon_java_nfe.model.Evento;
import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.repository.DocumentoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.EventoRepository;
import com.ergon_java_nfe.ergon_java_nfe.repository.SolicitacaoRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PersistenciaNfeServiceTest {

    @Mock SolicitacaoRepository solicitacoes;
    @Mock DocumentoRepository documentos;
    @Mock EventoRepository eventos;
    @Mock ObjectMapper objectMapper;
    @InjectMocks PersistenciaNfeService service;

    @Test
    void devePersistirPayloadCompletoERegistrarEventoUmaVez() {
        String chave = UUID.randomUUID().toString();
        Map<String, Object> payload = Map.of(
                "solicitacaoId", chave,
                "correlationId", "corr-1",
                "versaoContrato", 1,
                "emitente", Map.of("cnpj", "123"),
                "itens", java.util.List.of(Map.of("ncm", "00000000")));
        Solicitacao persistida = solicitacao(UUID.randomUUID(), chave);
        when(objectMapper.writeValueAsString(payload)).thenReturn("{\"payload\":\"completo\"}");
        when(solicitacoes.inserirSeIdempotencyKeyNova(any(), eq("corr-1"), eq(chave), anyString()))
                .thenReturn(1);
        when(solicitacoes.findByIdempotencyKey(chave)).thenReturn(Optional.of(persistida));

        RegistroSolicitacao resultado = service.receber(chave, "corr-1", payload);

        assertTrue(resultado.criada());
        assertSame(persistida, resultado.solicitacao());
        ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
        verify(solicitacoes).inserirSeIdempotencyKeyNova(any(), eq("corr-1"), eq(chave), json.capture());
        assertEquals("{\"payload\":\"completo\"}", json.getValue());
        verify(eventos).save(argThat(evento -> "SOLICITACAO_RECEBIDA".equals(evento.getTipo())));
    }

    @Test
    void mensagemDuplicadaRetornaRegistroExistenteSemCriarEventoNemDocumento() {
        String chave = UUID.randomUUID().toString();
        Solicitacao existente = solicitacao(UUID.randomUUID(), chave);
        when(objectMapper.writeValueAsString(anyMap())).thenReturn("{}");
        when(solicitacoes.inserirSeIdempotencyKeyNova(any(), anyString(), eq(chave), anyString()))
                .thenReturn(0);
        when(solicitacoes.findByIdempotencyKey(chave)).thenReturn(Optional.of(existente));

        RegistroSolicitacao resultado = service.receber(chave, "corr-diferente", Map.of("id", chave));

        assertFalse(resultado.criada());
        assertSame(existente, resultado.solicitacao());
        verifyNoInteractions(eventos, documentos);
    }

    private Solicitacao solicitacao(UUID id, String chave) {
        Solicitacao solicitacao = new Solicitacao();
        solicitacao.setId(id);
        solicitacao.setIdempotencyKey(chave);
        solicitacao.setCorrelationId("corr-1");
        solicitacao.setStatus(StatusSolicitacao.RECEBIDA);
        return solicitacao;
    }
}
