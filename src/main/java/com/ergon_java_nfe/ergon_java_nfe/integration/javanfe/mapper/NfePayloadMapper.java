package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.mapper;

import br.com.swconsultoria.nfe.schemas.TEnviNFe;

import java.util.Map;

/** Converte a fotografia fiscal recebida do backend para o contrato JAXB. */
public interface NfePayloadMapper {
    TEnviNFe mapear(Map<String, Object> payloadFiscalCompleto);
}
