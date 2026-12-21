package com.ergon_java_nfe.ergon_java_nfe.service;

import java.util.UUID;

/** XMLs em memória; o serviço de storage os persistirá na fase de armazenamento. */
public record XmlFiscalAssinado(UUID documentoId, String xmlGerado, String xmlAssinado,
                                String xmlGeradoRef, String xmlAssinadoRef) {}
