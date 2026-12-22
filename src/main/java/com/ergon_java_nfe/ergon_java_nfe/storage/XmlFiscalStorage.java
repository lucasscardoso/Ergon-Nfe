package com.ergon_java_nfe.ergon_java_nfe.storage;

import com.ergon_java_nfe.ergon_java_nfe.model.AmbienteFiscal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

@Component
public class XmlFiscalStorage {

    private static final ZoneId ZONA_FISCAL = ZoneId.of("America/Sao_Paulo");
    private final Path raizConfigurada;

    public XmlFiscalStorage(@Value("${ergon.storage.path}") String raizConfigurada) {
        if (raizConfigurada == null || raizConfigurada.isBlank()) {
            throw new IllegalArgumentException("ergon.storage.path é obrigatório");
        }
        this.raizConfigurada = Path.of(raizConfigurada).toAbsolutePath().normalize();
    }

    /** Persiste XML sob nfe/{ambiente}/{ano}/{mês}/{documento}; retorna referência relativa. */
    public String armazenar(AmbienteFiscal ambiente, Instant instanteFiscal,
                            UUID documentoId, TipoXmlFiscal tipo, String xml) throws IOException {
        if (ambiente == null || instanteFiscal == null || documentoId == null || tipo == null) {
            throw new IllegalArgumentException("Ambiente, instante, documento e tipo são obrigatórios");
        }
        if (xml == null || xml.isBlank()) {
            throw new IllegalArgumentException("O conteúdo XML é obrigatório");
        }

        var periodo = instanteFiscal.atZone(ZONA_FISCAL);
        Path raizNfe = raizConfigurada.resolve("nfe");
        Path diretorio = raizNfe.resolve(ambiente.name())
                .resolve(Integer.toString(periodo.getYear()))
                .resolve(String.format("%02d", periodo.getMonthValue()))
                .resolve(documentoId.toString())
                .normalize();
        if (!diretorio.startsWith(raizNfe)) {
            throw new IOException("Caminho de armazenamento XML inválido");
        }

        Files.createDirectories(diretorio);
        Path raizReal = raizConfigurada.toRealPath();
        Path diretorioReal = diretorio.toRealPath();
        if (!diretorioReal.startsWith(raizReal)) {
            throw new IOException("O diretório de XML resolve para fora da raiz configurada");
        }

        Path destino = diretorioReal.resolve(tipo.getNomeArquivo());
        if (Files.exists(destino, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isRegularFile(destino, LinkOption.NOFOLLOW_LINKS)
                    && Files.readString(destino, StandardCharsets.UTF_8).equals(xml)) {
                return referenciaRelativa(raizReal, destino);
            }
            throw new FileAlreadyExistsException("Já existe um XML diferente para este documento e etapa");
        }

        Path temporario = Files.createTempFile(diretorioReal, ".xml-", ".tmp");
        try {
            Files.writeString(temporario, xml, StandardCharsets.UTF_8,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            Files.move(temporario, destino);
        } finally {
            Files.deleteIfExists(temporario);
        }
        return referenciaRelativa(raizReal, destino);
    }

    /** Lê um XML previamente armazenado, confinado à raiz configurada. */
    public String ler(String referencia) throws IOException {
        if (referencia == null || referencia.isBlank()) {
            throw new IllegalArgumentException("A referência do XML é obrigatória");
        }
        Path destino = raizConfigurada.resolve(referencia).normalize();
        if (!destino.startsWith(raizConfigurada)) {
            throw new IOException("Caminho de armazenamento XML inválido");
        }
        if (!Files.isRegularFile(destino)) {
            throw new IOException("XML fiscal não encontrado no armazenamento");
        }
        return Files.readString(destino, StandardCharsets.UTF_8);
    }

    private String referenciaRelativa(Path raizReal, Path destino) {
        return raizReal.relativize(destino).toString().replace('\\', '/');
    }
}
