package com.ergon_java_nfe.ergon_java_nfe.storage;

import com.ergon_java_nfe.ergon_java_nfe.model.AmbienteFiscal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class XmlFiscalStorageTest {

    @TempDir Path raiz;

    @Test
    void armazenaXmlPorAmbientePeriodoEDocumentoEPermiteRetryIdentico() throws Exception {
        XmlFiscalStorage storage = new XmlFiscalStorage(raiz.toString());
        UUID documentoId = UUID.randomUUID();
        Instant instante = Instant.parse("2026-12-10T12:00:00Z");

        String referencia = storage.armazenar(AmbienteFiscal.HOMOLOGACAO, instante,
                documentoId, TipoXmlFiscal.GERADO, "<nfe/>\n");

        assertEquals("nfe/HOMOLOGACAO/2026/12/" + documentoId + "/gerado.xml", referencia);
        assertEquals("<nfe/>\n", Files.readString(raiz.resolve(referencia)));
        assertEquals(referencia, storage.armazenar(AmbienteFiscal.HOMOLOGACAO, instante,
                documentoId, TipoXmlFiscal.GERADO, "<nfe/>\n"));
    }

    @Test
    void naoSubstituiArquivoExistenteComConteudoDiferente() throws Exception {
        XmlFiscalStorage storage = new XmlFiscalStorage(raiz.toString());
        UUID documentoId = UUID.randomUUID();
        Instant instante = Instant.parse("2026-12-10T12:00:00Z");
        storage.armazenar(AmbienteFiscal.PRODUCAO, instante,
                documentoId, TipoXmlFiscal.ASSINADO, "<nfe>1</nfe>");

        assertThrows(FileAlreadyExistsException.class, () -> storage.armazenar(
                AmbienteFiscal.PRODUCAO, instante, documentoId,
                TipoXmlFiscal.ASSINADO, "<nfe>2</nfe>"));
    }
}
