package com.ergon_java_nfe.ergon_java_nfe.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record NfeSolicitacaoDTO(

        @NotBlank(message = "O ID da solicitação é obrigatório")
        @Pattern(regexp = "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$",
                message = "O ID da solicitação deve ser um UUID")
        String solicitacaoId,

        @NotBlank(message = "O correlationId é obrigatório")
        @Size(max = 100, message = "O correlationId deve ter até 100 caracteres")
        String correlationId,

        @NotNull(message = "A versão do contrato é obrigatória")
        @Min(value = 1, message = "A versão do contrato deve ser maior que zero")
        Integer versaoContrato,

        @NotNull(message = "A data da solicitação é obrigatória")
        Instant dataSolicitacao

) {
}
