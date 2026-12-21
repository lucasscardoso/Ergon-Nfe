package com.ergon_java_nfe.ergon_java_nfe.service;

import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Enumeration;

@Service
public class ValidadeCertificadoService {
    private static final Logger log = LoggerFactory.getLogger(ValidadeCertificadoService.class);
    private static final ZoneId ZONA_FISCAL = ZoneId.of("America/Sao_Paulo");

    private final JavaNfeProperties properties;
    private final Clock clock;

    public ValidadeCertificadoService(JavaNfeProperties properties) {
        this.properties = properties;
        this.clock = Clock.system(ZONA_FISCAL);
    }

    public ValidadeCertificadoResponse consultar() {
        String caminho = properties.getCertificadoPath();
        String senha = properties.getCertificadoSenha();
        if (caminho == null || caminho.isBlank() || senha == null || senha.isBlank()) {
            throw new IllegalStateException("Certificado A1 não está configurado");
        }

        try {
            KeyStore keystore = KeyStore.getInstance("PKCS12");
            try (InputStream input = Files.newInputStream(Path.of(caminho))) {
                keystore.load(input, senha.toCharArray());
            }

            X509Certificate certificado = localizarCertificadoAssinante(keystore, senha);
            var agora = clock.instant();
            LocalDate hoje = LocalDate.now(clock);
            LocalDate expiracao = certificado.getNotAfter().toInstant().atZone(ZONA_FISCAL).toLocalDate();
            boolean expirado = certificado.getNotAfter().toInstant().isBefore(agora);
            long diasRestantes = ChronoUnit.DAYS.between(hoje, expiracao);
            boolean avisar = expirado || !expiracao.isAfter(hoje.plusMonths(1));

            log.info("Certificado A1 consultado; dataExpiracao={}, diasRestantes={}, expirado={}, avisoExpiracao={}",
                    expiracao, diasRestantes, expirado, avisar);
            return new ValidadeCertificadoResponse(expiracao, diasRestantes, expirado, avisar);
        } catch (Exception e) {
            // Não registrar caminho, senha, alias ou detalhes internos do PFX.
            log.error("Falha ao consultar validade do certificado A1; exception={}", e.getClass().getSimpleName());
            throw new IllegalStateException("Não foi possível consultar a validade do certificado A1");
        }
    }

    private X509Certificate localizarCertificadoAssinante(KeyStore keystore, String senha) throws Exception {
        Enumeration<String> aliases = keystore.aliases();
        while (aliases.hasMoreElements()) {
            String alias = aliases.nextElement();
            if (!keystore.isKeyEntry(alias)) continue;
            // A leitura da chave confirma que este é o alias do certificado A1 assinante.
            keystore.getKey(alias, senha.toCharArray());
            if (keystore.getCertificate(alias) instanceof X509Certificate certificado) return certificado;
        }
        throw new IllegalStateException("PFX não contém certificado X.509 com chave privada");
    }
}
