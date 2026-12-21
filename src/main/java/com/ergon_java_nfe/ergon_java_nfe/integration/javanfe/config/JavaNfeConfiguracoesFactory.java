package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config;

import br.com.swconsultoria.certificado.Certificado;
import br.com.swconsultoria.certificado.CertificadoService;
import br.com.swconsultoria.nfe.dom.ConfiguracoesNfe;
import br.com.swconsultoria.nfe.dom.enuns.AmbienteEnum;
import br.com.swconsultoria.nfe.dom.enuns.EstadosEnum;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

@Component
public class JavaNfeConfiguracoesFactory {
    private static final Logger log = LoggerFactory.getLogger(JavaNfeConfiguracoesFactory.class);

    private final JavaNfeProperties properties;

    public JavaNfeConfiguracoesFactory(JavaNfeProperties properties) {
        this.properties = properties;
    }

    public ConfiguracoesNfe criar() {
        String ambienteInformado = exigir(properties.getAmbiente(), "ergon.nfe.ambiente");
        String ufInformada = exigir(properties.getUf(), "ergon.nfe.uf");
        String pastaSchemas = exigir(properties.getSchemasPath(), "ergon.nfe.schemas-path");
        String caminhoCertificado = exigir(properties.getCertificadoPath(), "ergon.nfe.certificado-path");
        String senhaCertificado = exigir(properties.getCertificadoSenha(), "ergon.nfe.certificado-senha");

        AmbienteEnum ambiente;
        try {
            ambiente = AmbienteEnum.valueOf(ambienteInformado.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("ergon.nfe.ambiente deve ser HOMOLOGACAO ou PRODUCAO");
        }
        if (ambiente == AmbienteEnum.PRODUCAO && !properties.isProducaoHabilitada()) {
            throw new IllegalStateException(
                    "Produção fiscal exige ergon.nfe.producao-habilitada=true explícito");
        }

        EstadosEnum estado;
        try {
            estado = EstadosEnum.valueOf(ufInformada.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("ergon.nfe.uf deve conter uma UF válida");
        }

        Path pasta = Path.of(pastaSchemas).toAbsolutePath().normalize();
        if (!Files.isDirectory(pasta)) {
            throw new IllegalStateException("Diretório de schemas fiscais não encontrado");
        }
        Path pfx = Path.of(caminhoCertificado).toAbsolutePath().normalize();
        if (!Files.isRegularFile(pfx)) {
            throw new IllegalStateException("Arquivo de certificado A1 não encontrado");
        }

        try {
            Certificado certificado = CertificadoService.certificadoPfx(pfx.toString(), senhaCertificado);
            ConfiguracoesNfe config = ConfiguracoesNfe.criarConfiguracoes(estado, ambiente, certificado, pasta.toString());
            log.info("Java_NFe: configuração pronta; UF={}, ambiente={}, certificadoA1=carregado, schemas=disponíveis",
                    estado, ambiente);
            return config;
        } catch (Exception e) {
            // A exceção pode conter detalhes sensíveis do certificado; não incluir a causa.
            log.error("Java_NFe: não foi possível inicializar certificado/configuração fiscal; ambiente={}, exception={}",
                    ambiente, e.getClass().getSimpleName());
            throw new IllegalStateException("Não foi possível inicializar as configurações Java_NFe");
        }
    }

    private String exigir(String valor, String nome) {
        if (valor == null || valor.isBlank()) {
            throw new IllegalStateException("Configuração obrigatória ausente: " + nome);
        }
        return valor.trim();
    }
}
