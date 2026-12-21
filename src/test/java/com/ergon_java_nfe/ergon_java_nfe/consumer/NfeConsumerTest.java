package com.ergon_java_nfe.ergon_java_nfe.consumer;

import com.ergon_java_nfe.ergon_java_nfe.dto.NfeSolicitacaoDTO;
import com.ergon_java_nfe.ergon_java_nfe.service.PersistenciaNfeService;
import com.ergon_java_nfe.ergon_java_nfe.service.PublicadorResultadoNfe;
import com.ergon_java_nfe.ergon_java_nfe.service.ProcessadorSolicitacaoNfe;
import com.ergon_java_nfe.ergon_java_nfe.service.RegistroSolicitacao;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class NfeConsumerTest {

    @Mock ObjectMapper objectMapper;
    @Mock Validator validator;
    @Mock PersistenciaNfeService persistencia;
    @Mock PublicadorResultadoNfe publicadorResultado;
    @Mock ProcessadorSolicitacaoNfe processador;
    @InjectMocks NfeConsumer consumer;

    @Test
    void mensagemValidaPersisteJsonCompleto() {
        String id = UUID.randomUUID().toString();
        String json = "payload-completo";
        Map<String, Object> payload = Map.of("solicitacaoId", id,
                "correlationId", "corr-1", "versaoContrato", 1,
                "dataSolicitacao", "2026-12-09T12:00:00Z",
                "emitente", Map.of("cnpj", "00000000000000"),
                "itens", java.util.List.of(Map.of("tributos", Map.of("icms", Map.of("origem", 0)))));
        when(objectMapper.readValue(json, Object.class)).thenReturn(payload);
        when(validator.validate(any(NfeSolicitacaoDTO.class))).thenReturn(Set.of());
        when(persistencia.receber(eq(id), eq("corr-1"), anyMap()))
                .thenReturn(new RegistroSolicitacao(new com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao(), true));

        assertDoesNotThrow(() -> consumer.receberSolicitacao(json));

        verify(persistencia).receber(eq(id), eq("corr-1"), argThat(map ->
                map.containsKey("emitente") && map.containsKey("itens")));
        verify(processador).processar(anyMap(), any(RegistroSolicitacao.class));
    }

    @Test
    void jsonInvalidoVaiParaRejeicaoSemPersistencia() {
        when(objectMapper.readValue("{", Object.class))
                .thenThrow(new IllegalArgumentException("JSON inválido"));

        assertThrows(AmqpRejectAndDontRequeueException.class,
                () -> consumer.receberSolicitacao("{"));
        verifyNoInteractions(persistencia);
    }

    @Test
    void contratoInvalidoVaiParaRejeicaoSemPersistencia() {
        String id = UUID.randomUUID().toString();
        NfeSolicitacaoDTO dto = dto(id, 1);
        when(objectMapper.readValue("payload", Object.class)).thenReturn(payload(dto));
        @SuppressWarnings("unchecked")
        ConstraintViolation<NfeSolicitacaoDTO> violation = mock(ConstraintViolation.class);
        when(violation.getPropertyPath()).thenReturn(null);
        when(violation.getMessage()).thenReturn("campo inválido");
        when(validator.validate(dto)).thenReturn(Set.of(violation));

        assertThrows(AmqpRejectAndDontRequeueException.class,
                () -> consumer.receberSolicitacao("payload"));
        verifyNoInteractions(persistencia);
    }

    @Test
    void versaoIncompativelVaiParaRejeicaoSemPersistencia() {
        String id = UUID.randomUUID().toString();
        NfeSolicitacaoDTO dto = dto(id, 2);
        when(objectMapper.readValue("payload", Object.class)).thenReturn(payload(dto));
        when(validator.validate(any(NfeSolicitacaoDTO.class))).thenReturn(Set.of());

        assertThrows(AmqpRejectAndDontRequeueException.class,
                () -> consumer.receberSolicitacao("payload"));
        verifyNoInteractions(persistencia);
    }

    @Test
    void falhaTransitoriaDePersistenciaPropagaParaContainerRabbit() {
        String id = UUID.randomUUID().toString();
        RuntimeException falha = new RuntimeException("banco indisponível");
        NfeSolicitacaoDTO dto = dto(id, 1);
        when(objectMapper.readValue("payload", Object.class)).thenReturn(payload(dto));
        when(validator.validate(any(NfeSolicitacaoDTO.class))).thenReturn(Set.of());
        when(persistencia.receber(eq(id), eq("corr-1"), anyMap())).thenThrow(falha);

        RuntimeException obtida = assertThrows(RuntimeException.class,
                () -> consumer.receberSolicitacao("payload"));
        assertSame(falha, obtida);
    }

    private NfeSolicitacaoDTO dto(String id, int versao) {
        return new NfeSolicitacaoDTO(id, "corr-1", versao, Instant.parse("2026-12-09T12:00:00Z"));
    }

    private Map<String, Object> payload(NfeSolicitacaoDTO dto) {
        return Map.of("solicitacaoId", dto.solicitacaoId(),
                "correlationId", dto.correlationId(),
                "versaoContrato", dto.versaoContrato(),
                "dataSolicitacao", dto.dataSolicitacao().toString());
    }
}
