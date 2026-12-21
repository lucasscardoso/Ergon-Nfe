package com.ergon_java_nfe.ergon_java_nfe.service;

import java.time.LocalDate;

public record ValidadeCertificadoResponse(
        LocalDate dataExpiracao,
        long diasRestantes,
        boolean expirado,
        boolean avisoExpiracao) {
}
