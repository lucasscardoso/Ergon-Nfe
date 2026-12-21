package com.ergon_java_nfe.ergon_java_nfe.consumer;

import com.ergon_java_nfe.ergon_java_nfe.service.PersistenciaNfeService;
import com.ergon_java_nfe.ergon_java_nfe.service.RegistroSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.service.PublicadorResultadoNfe;
import com.ergon_java_nfe.ergon_java_nfe.service.ProcessadorSolicitacaoNfe;
import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NfePayloadFixtureTest {

    @Test
    void fixturePdfAtravessaJacksonValidacaoEConsumerPreservandoPayloadFiscal() throws Exception {
        String json;
        try (InputStream fixture = getClass().getResourceAsStream(
                "/payloads/nfe-1001-plast-nova.json")) {
            if (fixture == null) throw new IllegalStateException("Fixture NF-e não encontrada");
            json = new String(fixture.readAllBytes(), StandardCharsets.UTF_8);
        }

        PersistenciaNfeService persistencia = mock(PersistenciaNfeService.class);
        PublicadorResultadoNfe publicador = mock(PublicadorResultadoNfe.class);
        when(persistencia.receber(anyString(), anyString(), anyMap()))
                .thenReturn(new RegistroSolicitacao(new Solicitacao(), true));
        try (var validatorFactory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = validatorFactory.getValidator();
            NfeConsumer consumer = new NfeConsumer(new ObjectMapper(), validator, persistencia, publicador,
                    mock(ProcessadorSolicitacaoNfe.class));

            assertDoesNotThrow(() -> consumer.receberSolicitacao(json));
        }

        verify(persistencia).receber(
                eq("bf712aa4-137d-4f6d-9a1e-5c3105392b70"),
                eq("teste-nfe-1001-plast-nova"),
                argThat((Map<String, Object> payload) ->
                        payload.containsKey("notaFiscal")
                                && payload.get("notaFiscal") instanceof Map<?, ?> notaFiscal
                                && notaFiscal.containsKey("itens")
                                && notaFiscal.containsKey("totais")));
        verify(publicador).publicar(eq("bf712aa4-137d-4f6d-9a1e-5c3105392b70"),
                eq("teste-nfe-1001-plast-nova"), eq("RECEBIDO_PELO_MOTOR"), eq("RECEBIDA"), anyString());
    }
}
