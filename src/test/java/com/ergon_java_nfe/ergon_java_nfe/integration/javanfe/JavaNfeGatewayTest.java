package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe;

import br.com.swconsultoria.nfe.schemas.TEnviNFe;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class JavaNfeGatewayTest {

    private final JavaNfeGateway gateway = new JavaNfeGateway();

    @Test
    void geraXmlComJaxbUsadoPelaBibliotecaSemAcessarSefaz() throws Exception {
        String xml = gateway.gerarXml(new TEnviNFe());

        assertTrue(xml.contains("<?xml"));
        assertTrue(xml.contains("enviNFe"));
    }
}
