package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe;

import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeConfiguracoesFactory;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class JavaNfeConfiguracoesFactoryTest {

    @Test
    void transmissaoDeHomologacaoFicaDesligadaPorPadraoSemAfetarChaveDeProducao() {
        JavaNfeProperties properties = new JavaNfeProperties();

        assertFalse(properties.isTransmissaoHomologacaoHabilitada());
        assertFalse(properties.isProducaoHabilitada());
    }

    @Test
    void habilitacaoDeTransmissaoDependeDoAmbienteSelecionado() {
        JavaNfeProperties properties = new JavaNfeProperties();
        properties.setAmbiente("HOMOLOGACAO");
        assertFalse(properties.isTransmissaoHabilitada());
        properties.setTransmissaoHomologacaoHabilitada(true);
        assertTrue(properties.isTransmissaoHabilitada());

        properties.setAmbiente("PRODUCAO");
        assertFalse(properties.isTransmissaoHabilitada());
        properties.setProducaoHabilitada(true);
        assertTrue(properties.isTransmissaoHabilitada());

        properties.setTransmissaoHomologacaoHabilitada(false);
        properties.setAmbiente("AMBIENTE_INVALIDO");
        assertFalse(properties.isTransmissaoHabilitada());
        properties.setAmbiente(" producao ");
        assertTrue(properties.isTransmissaoHabilitada());
    }

    @Test
    void producaoExigeHabilitacaoExplicitaAntesDeAcessarCertificado() {
        JavaNfeProperties properties = new JavaNfeProperties();
        properties.setAmbiente("PRODUCAO");
        properties.setUf("SP");
        properties.setSchemasPath("schemas");
        properties.setCertificadoPath("certificado.pfx");
        properties.setCertificadoSenha("nao-registrar");

        IllegalStateException erro = assertThrows(IllegalStateException.class,
                () -> new JavaNfeConfiguracoesFactory(properties).criar());

        assertTrue(erro.getMessage().contains("producao-habilitada=true"));
        assertFalse(erro.getMessage().contains("nao-registrar"));
    }

    @Test
    void inicializacaoSemCertificadoFalhaSomenteQuandoConfiguracaoFiscalForSolicitada() {
        JavaNfeProperties properties = new JavaNfeProperties();
        JavaNfeConfiguracoesFactory factory = new JavaNfeConfiguracoesFactory(properties);

        IllegalStateException erro = assertThrows(IllegalStateException.class, factory::criar);

        assertTrue(erro.getMessage().contains("ergon.nfe.uf"));
    }
}
