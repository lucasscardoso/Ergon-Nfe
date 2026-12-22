package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service;

import br.com.swconsultoria.nfe.Assinar;
import br.com.swconsultoria.nfe.Nfe;
import br.com.swconsultoria.nfe.Validar;
import br.com.swconsultoria.nfe.dom.ConfiguracoesNfe;
import br.com.swconsultoria.nfe.dom.enuns.AssinaturaEnum;
import br.com.swconsultoria.nfe.dom.enuns.DocumentoEnum;
import br.com.swconsultoria.nfe.dom.enuns.ServicosEnum;
import br.com.swconsultoria.nfe.exception.NfeException;
import br.com.swconsultoria.nfe.schemas.TEnviNFe;
import br.com.swconsultoria.nfe.schemas.TRetConsSitNFe;
import br.com.swconsultoria.nfe.schemas.TRetEnviNFe;
import br.com.swconsultoria.nfe.schemas.TRetConsReciNFe;
import br.com.swconsultoria.nfe.schemas.TProtNFe;
import br.com.swconsultoria.nfe.schemas_eventos.TEnvEventoCancelamento;
import br.com.swconsultoria.nfe.schemas_eventos.TRetEnvEventoCancelamento;
import br.com.swconsultoria.nfe.schemas_eventos.TRetEventoCancelamento;
import br.com.swconsultoria.nfe.dom.Evento;
import br.com.swconsultoria.nfe.util.CancelamentoUtil;
import br.com.swconsultoria.nfe.util.XmlNfeUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.xml.sax.ErrorHandler;
import org.xml.sax.SAXParseException;

import javax.xml.bind.JAXBException;
import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;
import java.io.File;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.concurrent.TimeUnit;

/** Encapsula os pontos de entrada da biblioteca fiscal em um único componente. */
@Component
public class JavaNfeGateway {
    private static final Logger log = LoggerFactory.getLogger(JavaNfeGateway.class);
    private static final Pattern SENSITIVE_DIGITS = Pattern.compile("(?<!\\d)(?:\\d[ .()/-]?){10,15}(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}", Pattern.CASE_INSENSITIVE);

    public String gerarXml(TEnviNFe envelope) throws JAXBException, NfeException {
        Objects.requireNonNull(envelope, "envelope");
        return XmlNfeUtil.objectToXml(envelope);
    }

    public boolean validarXml(ConfiguracoesNfe configuracoes, String xml) {
        Objects.requireNonNull(configuracoes, "configuracoes");
        Objects.requireNonNull(xml, "xml");
        boolean valido = new Validar().isValidXml(configuracoes, xml, ServicosEnum.ENVIO);
        if (!valido) {
            List<String> diagnosticos = diagnosticarXml(configuracoes, xml);
            log.warn("Java_NFe: XML rejeitado pelo XSD de envio; diagnosticos={}",
                    diagnosticos.isEmpty() ? "a biblioteca não retornou detalhe" : String.join(" | ", diagnosticos));
        }
        return valido;
    }

    private List<String> diagnosticarXml(ConfiguracoesNfe configuracoes, String xml) {
        List<String> erros = new ArrayList<>();
        String caminhoSchema = configuracoes.getPastaSchemas() + System.getProperty("file.separator")
                + ServicosEnum.ENVIO.getXsd();
        try {
            SchemaFactory factory = SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI);
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "file");
            var schema = factory.newSchema(new File(caminhoSchema));
            var validator = schema.newValidator();
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            validator.setProperty(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "file");
            validator.setErrorHandler(new ErrorHandler() {
                @Override public void warning(SAXParseException e) { registrar(e); }
                @Override public void error(SAXParseException e) { registrar(e); }
                @Override public void fatalError(SAXParseException e) { registrar(e); }
                private void registrar(SAXParseException e) {
                    if (erros.size() < 5) {
                        String motivo = EMAIL.matcher(e.getMessage()).replaceAll("[EMAIL]");
                        motivo = SENSITIVE_DIGITS.matcher(motivo).replaceAll("[DADO_NUMERICO_REDACTED]");
                        erros.add("linha=" + e.getLineNumber() + ", coluna=" + e.getColumnNumber() + ", motivo=" + motivo);
                    }
                }
            });
            validator.validate(new StreamSource(new StringReader(xml)));
        } catch (Exception e) {
            if (erros.size() < 5) erros.add("diagnóstico=" + e.getClass().getSimpleName() + ": "
                    + String.valueOf(e.getMessage()).replaceAll("[\\r\\n\\t]+", " "));
        }
        return erros;
    }

    public String assinarXml(ConfiguracoesNfe configuracoes, String xml) throws NfeException {
        Objects.requireNonNull(configuracoes, "configuracoes");
        Objects.requireNonNull(xml, "xml");
        return Assinar.assinaNfe(configuracoes, xml, AssinaturaEnum.NFE);
    }

    /** A biblioteca também oferece este fluxo combinado: validação seguida de assinatura. */
    public TEnviNFe montarValidarAssinar(ConfiguracoesNfe configuracoes,
                                         TEnviNFe envelope) throws NfeException {
        Objects.requireNonNull(configuracoes, "configuracoes");
        Objects.requireNonNull(envelope, "envelope");
        return Nfe.montaNfe(configuracoes, envelope, true);
    }

    public TRetEnviNFe transmitir(ConfiguracoesNfe configuracoes,
                                 TEnviNFe envelope) throws NfeException {
        Objects.requireNonNull(configuracoes, "configuracoes");
        Objects.requireNonNull(envelope, "envelope");
        return Nfe.enviarNfe(configuracoes, envelope, DocumentoEnum.NFE);
    }

    /** Envio síncrono ou consulta limitada do recibo assíncrono, sem registrar XML no log. */
    public ResultadoTransmissao transmitirEAguardar(ConfiguracoesNfe configuracoes, TEnviNFe envelope)
            throws NfeException {
        TRetEnviNFe retorno = transmitir(configuracoes, envelope);
        if (retorno == null) throw new NfeException("SEFAZ retornou resposta vazia");
        if (retorno.getProtNFe() != null && retorno.getProtNFe().getInfProt() != null) {
            return new ResultadoTransmissao(retorno.getCStat(), retorno.getXMotivo(),
                    retorno.getProtNFe(), null);
        }
        String recibo = retorno.getInfRec() == null ? null : retorno.getInfRec().getNRec();
        if (recibo == null || recibo.isBlank()) {
            return new ResultadoTransmissao(retorno.getCStat(), retorno.getXMotivo(), null, null);
        }
        log.info("SEFAZ: lote recebido; iniciando consulta limitada do recibo");
        TRetConsReciNFe consulta = null;
        for (int tentativa = 1; tentativa <= 15; tentativa++) {
            try {
                TimeUnit.SECONDS.sleep(1);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new NfeException("Consulta do recibo interrompida", e);
            }
            consulta = Nfe.consultaRecibo(configuracoes, recibo, DocumentoEnum.NFE);
            if (consulta != null && !"105".equals(consulta.getCStat())) break;
            log.info("SEFAZ: recibo ainda em processamento; tentativa={}/15", tentativa);
        }
        if (consulta == null) throw new NfeException("SEFAZ não retornou resultado para o recibo");
        TProtNFe protocolo = consulta.getProtNFe() == null || consulta.getProtNFe().isEmpty()
                ? null : consulta.getProtNFe().get(0);
        return new ResultadoTransmissao(consulta.getCStat(), consulta.getXMotivo(), protocolo, recibo);
    }

    public record ResultadoTransmissao(String codigo, String motivo, TProtNFe protocolo, String recibo) {}

    /** Retoma a consulta de um lote já recebido pela SEFAZ, sem transmitir o XML novamente. */
    public ResultadoTransmissao consultarRecibo(ConfiguracoesNfe configuracoes, String recibo)
            throws NfeException {
        Objects.requireNonNull(configuracoes, "configuracoes");
        if (recibo == null || recibo.isBlank()) {
            throw new IllegalArgumentException("O número do recibo é obrigatório");
        }
        TRetConsReciNFe consulta = Nfe.consultaRecibo(configuracoes, recibo, DocumentoEnum.NFE);
        if (consulta == null) throw new NfeException("SEFAZ não retornou resultado para o recibo");
        TProtNFe protocolo = consulta.getProtNFe() == null || consulta.getProtNFe().isEmpty()
                ? null : consulta.getProtNFe().get(0);
        return new ResultadoTransmissao(consulta.getCStat(), consulta.getXMotivo(), protocolo, recibo);
    }

    public TRetConsSitNFe consultarSituacao(ConfiguracoesNfe configuracoes,
                                            String chaveAcesso) throws NfeException {
        Objects.requireNonNull(configuracoes, "configuracoes");
        if (chaveAcesso == null || !chaveAcesso.matches("[0-9]{44}")) {
            throw new IllegalArgumentException("A chave de acesso deve conter 44 dígitos");
        }
        return Nfe.consultaXml(configuracoes, chaveAcesso, DocumentoEnum.NFE);
    }

    public ResultadoCancelamento cancelar(ConfiguracoesNfe configuracoes, String chaveAcesso,
            String protocolo, String cnpjEmitente, String motivo) throws NfeException {
        Objects.requireNonNull(configuracoes, "configuracoes");
        if (chaveAcesso == null || !chaveAcesso.matches("[0-9]{44}"))
            throw new IllegalArgumentException("Chave de acesso inválida para cancelamento");
        if (protocolo == null || protocolo.isBlank())
            throw new IllegalArgumentException("Protocolo de autorização obrigatório para cancelamento");
        if (cnpjEmitente == null || !cnpjEmitente.matches("[0-9]{14}"))
            throw new IllegalArgumentException("CNPJ do emitente inválido para cancelamento");
        if (motivo == null || motivo.trim().length() < 15 || motivo.trim().length() > 255)
            throw new IllegalArgumentException("Motivo deve conter entre 15 e 255 caracteres");

        Evento evento = new Evento();
        evento.setChave(chaveAcesso);
        evento.setProtocolo(protocolo);
        evento.setCnpj(cnpjEmitente);
        evento.setMotivo(motivo.trim());
        // O container pode operar em UTC, enquanto a SEFAZ interpreta o evento
        // no fuso fiscal brasileiro. Use o horário de São Paulo explicitamente
        // para evitar enviar dhEvento algumas horas no futuro (rejeição 578).
        evento.setDataEvento(java.time.LocalDateTime.now(java.time.ZoneId.of("America/Sao_Paulo")));
        TEnvEventoCancelamento envelope = CancelamentoUtil.montaCancelamento(evento, configuracoes);
        TRetEnvEventoCancelamento retorno = Nfe.cancelarNfe(configuracoes, envelope, true, DocumentoEnum.NFE);
        if (retorno == null || retorno.getRetEvento() == null || retorno.getRetEvento().isEmpty()) {
            return new ResultadoCancelamento(retorno == null ? "SEM_RETORNO" : retorno.getCStat(),
                    retorno == null ? "SEFAZ não retornou evento de cancelamento" : retorno.getXMotivo(), null, null);
        }
        TRetEventoCancelamento eventoRetornado = retorno.getRetEvento().get(0);
        var info = eventoRetornado.getInfEvento();
        if (info == null) return new ResultadoCancelamento(retorno.getCStat(), retorno.getXMotivo(), null, null);
        return new ResultadoCancelamento(info.getCStat(), info.getXMotivo(), info.getNProt(), info.getChNFe());
    }

    public record ResultadoCancelamento(String codigo, String motivo, String protocolo, String chaveAcesso) {}
}
