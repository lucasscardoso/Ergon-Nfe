package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.mapper;

import br.com.swconsultoria.nfe.schemas.TEnviNFe;
import br.com.swconsultoria.nfe.util.XmlNfeUtil;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.InputStream;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Mapper fiscal parametrizado pelo ambiente configurado. Os dados tributários
 * são recebidos por item (preferencialmente da fotografia normalizada em
 * memoriaCalculo.itens[i].tributacao, validada pelo backend) e nenhum NCM,
 * CFOP, CST ou CSOSN é fixado neste código.
 */
@Component
public class PerfilPainelSimplesHomologacaoMapper implements NfePayloadMapper {
    private static final String NS = "http://www.portalfiscal.inf.br/nfe";
    private static final Set<String> CODIGOS_PAGAMENTO = Set.of(
            "01", "02", "03", "04", "05", "10", "11", "12", "13", "14", "15", "16",
            "17", "18", "19", "20", "21", "22", "23", "24", "90", "91", "99");
    private static final Set<String> CODIGOS_BANDEIRA_CARTAO = Set.of(
            "01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "17", "23", "26", "27", "99");
    private static final Set<String> CST_IPI_TRIBUTADO = Set.of("00", "49", "50", "99");
    private static final Set<String> CST_IPI_NAO_TRIBUTADO = Set.of("01", "02", "03", "04", "05", "51", "52", "53", "54", "55");
    private static final Set<String> CST_PIS_ALIQUOTA = Set.of("01", "02");
    private static final Set<String> CST_PIS_NAO_TRIBUTADO = Set.of("04", "05", "06", "07", "08", "09");
    private static final Set<String> CSOSN_SEM_ICMS = Set.of("102", "103", "300", "400");
    private static final Set<String> CSOSN_COM_ST = Set.of("201", "202", "203");
    private static final Set<String> CSOSN_COM_CREDITO = Set.of("101", "201");
    private static final Set<String> CST_ICMS_COM_BASE = Set.of("00", "10", "20", "70");
    private static final Set<String> CST_ICMS_COM_ST = Set.of("10", "70");
    private static final Set<String> CST_ICMS_COM_FCP = Set.of("10", "20", "70");
    private static final Set<String> TIPOS_DOCUMENTO_REFERENCIADO = Set.of("NFe");
    private static final ZoneId ZONA_FISCAL = ZoneId.of("America/Sao_Paulo");
    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    private final JavaNfeProperties properties;

    public PerfilPainelSimplesHomologacaoMapper(JavaNfeProperties properties) {
        this.properties = properties;
    }

    @Override
    public TEnviNFe mapear(Map<String, Object> payload) {
        validarAmbiente();
        Map<String, Object> fiscal = map(payload.get("dadosFiscais"), "dadosFiscais");
        Map<String, Object> identificacao = map(fiscal.get("identificacao"), "identificacao");
        Map<String, Object> emitente = map(fiscal.get("emitente"), "emitente");
        Map<String, Object> destinatario = map(fiscal.get("destinatario"), "destinatario");
        Map<String, Object> transporte = map(fiscal.get("transportePagamento"), "transportePagamento");
        Map<String, Object> complementos = mapOuVazio(fiscal.get("complementos"));
        List<Map<String, Object>> produtos = maps(fiscal.get("produtos"), "produtos");
        if (produtos.isEmpty()) throw new IllegalArgumentException("A NF-e exige ao menos um item");
        String crt = texto(emitente, "crt");
        exigir(Set.of("1", "2", "3").contains(crt), "Emitente: informe o regime tributário (CRT) 1, 2 ou 3");
        for (int i = 0; i < produtos.size(); i++) {
            Map<String, Object> produto = produtos.get(i);
            String ncm = digitos(texto(produto, "ncm"));
            boolean servico = "SERVICO".equalsIgnoreCase(texto(produto, "tipo"));
            exigir(servico ? (ncm.isBlank() || ncm.length() == 2 || ncm.length() == 8) : ncm.length() == 8,
                    "Item " + (i + 1) + ": NCM de produto deve conter 8 dígitos (serviço admite 00 ou 8 dígitos)");
            exigir(digitos(texto(produto, "cfop")).length() == 4,
                    "Item " + (i + 1) + ": CFOP deve conter 4 dígitos");
        }

        try {
            Document doc = carregarModelo();
            Element envi = doc.getDocumentElement();
            Element nfe = first(envi, "NFe");
            Element inf = first(nfe, "infNFe");
            Element ide = first(inf, "ide");
            Element emit = first(inf, "emit");
            Element dest = first(inf, "dest");

            preencherIdentificacao(ide, inf, identificacao, payload, emitente, destinatario, transporte);
            preencherEmitente(emit, emitente, crt);
            preencherDestinatario(dest, destinatario);
            preencherReferenciados(ide, fiscal, complementos);
            preencherEnderecoEntrega(inf, complementos);
            Map<String, Object> memoria = mapOuVazio(fiscal.get("memoriaCalculo"));
            preencherItens(inf, produtos, memoria, crt);
            BigDecimal valorNota = preencherTotais(inf, produtos, memoria, crt);
            preencherTransporte(inf, transporte, emitente);
            preencherCobranca(inf, fiscal);
            preencherPagamento(inf, transporte, valorNota);
            preencherIntermediador(inf, transporte);
            preencherComplemento(inf, complementos, transporte);
            preencherAgropecuario(inf, complementos);
            return XmlNfeUtil.xmlToObject(xml(doc), TEnviNFe.class);
        } catch (Exception e) {
            if (e instanceof IllegalArgumentException iae) throw iae;
            throw new IllegalStateException("Não foi possível mapear a solicitação para o XML NF-e do ambiente configurado", e);
        }
    }

    private void validarAmbiente() {
        String ambiente = properties.getAmbiente() == null ? "" : properties.getAmbiente().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("HOMOLOGACAO", "PRODUCAO").contains(ambiente)) {
            throw new IllegalStateException("ergon.nfe.ambiente deve ser HOMOLOGACAO ou PRODUCAO");
        }
        if ("PRODUCAO".equals(ambiente) && !properties.isProducaoHabilitada()) {
            throw new IllegalStateException("Produção fiscal exige ergon.nfe.producao-habilitada=true explícito");
        }
    }

    private String ambiente() {
        return properties.getAmbiente().trim().toUpperCase(Locale.ROOT);
    }

    private Document carregarModelo() throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        try (InputStream in = new ClassPathResource("templates/painel-simples-homologacao.xml").getInputStream()) {
            return factory.newDocumentBuilder().parse(new InputSource(in));
        }
    }

    private void preencherIdentificacao(Element ide, Element inf, Map<String, Object> dados,
                                        Map<String, Object> envelope, Map<String, Object> emitente,
                                        Map<String, Object> destinatario, Map<String, Object> transporte) {
        String data = texto(dados, "dataEmissao");
        LocalDate dia = data.isBlank() ? LocalDate.now(ZONA_FISCAL) : LocalDate.parse(data.substring(0, 10));
        String hora = texto(dados, "horaEmissao");
        java.time.LocalTime horario = hora.isBlank() ? java.time.LocalTime.now(ZONA_FISCAL)
                : java.time.LocalTime.parse(hora);
        OffsetDateTime emissao = OffsetDateTime.of(dia, horario.truncatedTo(ChronoUnit.SECONDS),
                ZONA_FISCAL.getRules().getOffset(java.time.Instant.now()));
        String dataSaida = texto(dados, "dataSaida");
        LocalDate diaSaida = dataSaida.isBlank() ? dia : LocalDate.parse(dataSaida.substring(0, 10));
        String horaSaida = texto(dados, "horaSaida");
        java.time.LocalTime horarioSaida = horaSaida.isBlank() ? horario : java.time.LocalTime.parse(horaSaida);
        OffsetDateTime saida = OffsetDateTime.of(diaSaida, horarioSaida.truncatedTo(ChronoUnit.SECONDS),
                ZONA_FISCAL.getRules().getOffset(java.time.Instant.now()));
        String cnf = String.format(Locale.ROOT, "%08d",
                Math.floorMod(UUID.fromString(texto(envelope, "solicitacaoId")).hashCode(), 100_000_000));
        String numero = texto(dados, "numero");
        String serie = texto(dados, "serie");
        exigir(numero.matches("[1-9][0-9]{0,8}"), "Número da NF-e ausente ou inválido");
        exigir(serie.matches("[1-9][0-9]{0,2}"), "Série da NF-e ausente ou inválida");
        String cnpj = digitos(texto(emitente, "cnpj"));
        String ufOrigem = texto(emitente, "uf").toUpperCase(Locale.ROOT);
        String ufDestino = texto(destinatario, "uf").toUpperCase(Locale.ROOT);
        String cuf = codigoUf(ufOrigem);
        String chave = montarChave(emissao, cuf, cnpj, serie, numero, cnf);
        String idDest = "EX".equalsIgnoreCase(ufDestino) ? "3" : (ufOrigem.equals(ufDestino) ? "1" : "2");
        if (ufOrigem.isBlank() || ufDestino.isBlank()) idDest = "1";
        set(ide, "cUF", cuf);
        set(ide, "cNF", cnf); set(ide, "nNF", numero); set(ide, "serie", serie);
        set(ide, "natOp", texto(dados, "naturezaOperacao"));
        set(ide, "dhEmi", DATA_HORA.format(emissao));
        set(ide, "dhSaiEnt", DATA_HORA.format(saida));
        set(ide, "tpNF", "1"); set(ide, "idDest", idDest);
        set(ide, "cMunFG", codigoMunicipioEmitente(emitente));
        set(ide, "tpAmb", "PRODUCAO".equals(ambiente()) ? "1" : "2");
        set(ide, "finNFe", valorOu(texto(dados, "finalidade"), "1"));
        String indFinal = texto(dados, "indFinal");
        exigir(Set.of("0", "1").contains(indFinal), "Informe indFinal: 0 para operação normal ou 1 para consumidor final");
        set(ide, "indFinal", indFinal);
        set(ide, "indPres", valorOu(texto(transporte, "tipoAtendimento"), "9"));
        set(ide, "indIntermed", valorOu(texto(transporte, "intermediador"), "0"));
        if (!texto(dados, "horaSaida").isBlank()) set(ide, "dhSaiEnt", DATA_HORA.format(saida));
        inf.setAttribute("Id", "NFe" + chave);
        set(ide, "cDV", chave.substring(43));
    }

    private String codigoUf(String uf) {
        return switch (uf) {
            case "RO" -> "11"; case "AC" -> "12"; case "AM" -> "13"; case "RR" -> "14"; case "PA" -> "15";
            case "AP" -> "16"; case "TO" -> "17"; case "MA" -> "21"; case "PI" -> "22"; case "CE" -> "23";
            case "RN" -> "24"; case "PB" -> "25"; case "PE" -> "26"; case "AL" -> "27"; case "SE" -> "28";
            case "BA" -> "29"; case "MG" -> "31"; case "ES" -> "32"; case "RJ" -> "33"; case "SP" -> "35";
            case "PR" -> "41"; case "SC" -> "42"; case "RS" -> "43"; case "MS" -> "50"; case "MT" -> "51";
            case "GO" -> "52"; case "DF" -> "53";
            default -> throw new IllegalArgumentException("UF do emitente inválida: " + uf);
        };
    }

    private String codigoMunicipioEmitente(Map<String, Object> emitente) {
        String ibge = digitos(texto(emitente, "codigoMunicipioIbge"));
        if (ibge.length() == 7) return ibge;
        return codigoMunicipio(texto(emitente, "municipio"), texto(emitente, "uf"));
    }

    private void preencherEmitente(Element emit, Map<String, Object> d, String crt) {
        set(emit, "CNPJ", digitos(texto(d, "cnpj")));
        set(emit, "xNome", limitar(texto(d, "razaoSocial"), 60));
        set(emit, "IE", digitos(texto(d, "inscricaoEstadual")));
        set(emit, "CRT", crt);
        Element end = first(emit, "enderEmit");
        String uf = texto(d, "uf").toUpperCase(Locale.ROOT);
        preencherEndereco(end, d, codigoMunicipioEmitente(d));
        set(end, "xMun", limitar(texto(d, "municipio"), 60));
        set(end, "UF", uf);
        set(end, "CEP", digitos(texto(d, "cep")));
        setDirectIfPresent(end, "fone", digitos(texto(d, "telefone")).isBlank()
                ? null : digitos(texto(d, "telefone")));
    }

    private String preencherDestinatario(Element dest, Map<String, Object> d) {
        String documento = digitos(texto(d, "cnpjCpf"));
        exigir(documento.length() == 11 || documento.length() == 14, "CNPJ/CPF do destinatário inválido");
        Element doc = first(dest, "CNPJ");
        doc.getParentNode().removeChild(doc);
        Element novoDoc = element(dest.getOwnerDocument(), documento.length() == 11 ? "CPF" : "CNPJ", documento);
        dest.insertBefore(novoDoc, dest.getFirstChild());
        set(dest, "xNome", limitar(texto(d, "razaoSocial"), 60));
        String ie = digitos(texto(d, "inscricaoEstadual"));
        String indicadorIe = texto(d, "indicadorIe");
        if (indicadorIe.isBlank()) indicadorIe = ie.isBlank() ? "9" : "1";
        exigir(Set.of("1", "2", "9").contains(indicadorIe), "Indicador de IE do destinatário inválido");
        set(dest, "indIEDest", indicadorIe);
        Element antigoIe = direct(dest, "IE");
        if (!ie.isBlank()) {
            if (antigoIe == null) {
                Element ieEl = element(dest.getOwnerDocument(), "IE", ie);
                Element ind = direct(dest, "indIEDest");
                dest.insertBefore(ieEl, ind == null ? null : ind.getNextSibling());
            } else antigoIe.setTextContent(ie);
        } else if (antigoIe != null) dest.removeChild(antigoIe);
        Element end = first(dest, "enderDest");
        String municipio = texto(d, "municipio");
        String codMunicipio = digitos(texto(d, "codigoMunicipioIbge")).length() == 7
                ? digitos(texto(d, "codigoMunicipioIbge")) : codigoMunicipio(municipio, texto(d, "uf"));
        preencherEndereco(end, d, codMunicipio);
        set(end, "xMun", limitar(municipio, 60)); set(end, "UF", texto(d, "uf").toUpperCase(Locale.ROOT));
        set(end, "CEP", digitos(texto(d, "cep")));
        setDirectIfPresent(end, "fone", digitos(texto(d, "telefone")).isBlank()
                ? null : digitos(texto(d, "telefone")));
        Element email = direct(dest, "email");
        if (!texto(d, "email").isBlank()) {
            if (email == null) dest.appendChild(element(dest.getOwnerDocument(), "email", texto(d, "email")));
            else email.setTextContent(texto(d, "email"));
        } else if (email != null) dest.removeChild(email);
        return indicadorIe;
    }

    private void preencherReferenciados(Element ide, Map<String, Object> fiscal, Map<String, Object> complementos) {
        List<Map<String, Object>> documentos = complementos.get("documentosReferenciados") instanceof List<?>
                ? maps(complementos.get("documentosReferenciados"), "complementos.documentosReferenciados") : List.of();
        if (documentos.isEmpty()) {
            String chave = digitos(texto(complementos, "chaveAcessoReferenciada"));
            if (!chave.isBlank()) {
                exigir(chave.length() == 44, "Chave de acesso referenciada deve conter 44 dígitos");
                boolean sigilo = booleano(complementos, "sigiloFiscal");
                if (sigilo) exigir("00000000".equals(chave.substring(35, 43)),
                        "Referência sigilosa exige chave com o código numérico (cNF) zerado");
                Element ref = ide.getOwnerDocument().createElementNS(NS, "NFref");
                ref.appendChild(element(ide.getOwnerDocument(), sigilo ? "refNFeSig" : "refNFe", chave));
                ide.appendChild(ref);
            }
            return;
        }
        for (Map<String, Object> d : documentos) {
            String chave = digitos(texto(d, "chave"));
            if (chave.isBlank()) continue;
            String tipo = valorOu(texto(d, "tipo"), texto(complementos, "tipoDocumentoReferenciado"));
            exigir(TIPOS_DOCUMENTO_REFERENCIADO.contains(tipo), "Documento referenciado do tipo " + tipo + " ainda não suportado no XML");
            exigir(chave.length() == 44, "Chave de acesso referenciada deve conter 44 dígitos");
            boolean sigilo = booleano(d, "sigiloFiscal") || booleano(complementos, "sigiloFiscal");
            if (sigilo) exigir("00000000".equals(chave.substring(35, 43)),
                    "Referência sigilosa exige chave com o código numérico (cNF) zerado");
            Element ref = ide.getOwnerDocument().createElementNS(NS, "NFref");
            ref.appendChild(element(ide.getOwnerDocument(), sigilo ? "refNFeSig" : "refNFe", chave));
            ide.appendChild(ref);
        }
    }

    private void preencherEnderecoEntrega(Element inf, Map<String, Object> dados) {
        List<String> camposEndereco = List.of("cepEntrega", "logradouroEntrega", "numeroEntrega", "bairroEntrega", "municipioEntrega", "ufEntrega");
        boolean informado = camposEndereco.stream().anyMatch(campo -> !texto(dados, campo).isBlank())
                || !texto(dados, "nomeRecebedor").isBlank() || !texto(dados, "cnpjRecebedor").isBlank();
        if (!informado) return;
        String documento = digitos(texto(dados, "cnpjRecebedor"));
        exigir(documento.length() == 11 || documento.length() == 14,
                "Endereço de entrega: informe um CPF/CNPJ válido do recebedor");
        exigir(camposEndereco.stream().allMatch(campo -> !texto(dados, campo).isBlank()),
                "Endereço de entrega: preencha CEP, logradouro, número, bairro, município e UF");
        Document doc = inf.getOwnerDocument();
        Element entrega = doc.createElementNS(NS, "entrega");
        entrega.appendChild(element(doc, documento.length() == 11 ? "CPF" : "CNPJ", documento));
        adicionarSePreenchido(entrega, "xNome", texto(dados, "nomeRecebedor"), 60);
        entrega.appendChild(element(doc, "xLgr", limitar(texto(dados, "logradouroEntrega"), 60)));
        entrega.appendChild(element(doc, "nro", limitar(texto(dados, "numeroEntrega"), 60)));
        adicionarSePreenchido(entrega, "xCpl", texto(dados, "complementoEntrega"), 60);
        entrega.appendChild(element(doc, "xBairro", limitar(texto(dados, "bairroEntrega"), 60)));
        String ibge = digitos(texto(dados, "ibgeMunicipioEntrega"));
        String municipio = texto(dados, "municipioEntrega");
        String uf = texto(dados, "ufEntrega").toUpperCase(Locale.ROOT);
        entrega.appendChild(element(doc, "cMun", ibge.length() == 7 ? ibge : codigoMunicipio(municipio, uf)));
        entrega.appendChild(element(doc, "xMun", limitar(municipio, 60)));
        entrega.appendChild(element(doc, "UF", uf));
        entrega.appendChild(element(doc, "CEP", digitos(texto(dados, "cepEntrega"))));
        entrega.appendChild(element(doc, "cPais", "1058"));
        entrega.appendChild(element(doc, "xPais", valorOu(texto(dados, "paisEntrega"), "Brasil")));
        adicionarSePreenchido(entrega, "fone", digitos(texto(dados, "telefoneEntrega")), 14);
        adicionarSePreenchido(entrega, "email", texto(dados, "emailEntrega"), 60);
        adicionarSePreenchido(entrega, "IE", digitos(texto(dados, "inscricaoEstadualRecebedor")), 14);
        Element primeiroItem = direct(inf, "det");
        inf.insertBefore(entrega, primeiroItem);
    }

    private void adicionarSePreenchido(Element parent, String nome, String valor, int maximo) {
        if (valor != null && !valor.isBlank()) {
            parent.appendChild(element(parent.getOwnerDocument(), nome, limitar(valor, maximo)));
        }
    }

    private void preencherEndereco(Element end, Map<String, Object> d, String cMun) {
        set(end, "xLgr", limitar(texto(d, "logradouro"), 60)); set(end, "nro", valorOu(texto(d, "numero"), "S/N"));
        set(end, "xBairro", limitar(texto(d, "bairro"), 60)); set(end, "cMun", cMun);
        set(end, "cPais", "1058"); set(end, "xPais", "Brasil");
        String complemento = texto(d, "complemento");
        Element cpl = direct(end, "xCpl");
        if (!complemento.isBlank()) {
            if (cpl == null) end.insertBefore(element(end.getOwnerDocument(), "xCpl", limitar(complemento, 60)), direct(end, "nro").getNextSibling());
            else cpl.setTextContent(limitar(complemento, 60));
        } else if (cpl != null) end.removeChild(cpl);
    }

    private void preencherItens(Element inf, List<Map<String, Object>> produtos, Map<String, Object> memoria, String crt) {
        Element total = direct(inf, "total");
        Element modelo = direct(inf, "det");
        List<Map<String, Object>> itensMemoria = memoria.get("itens") instanceof List<?>
                ? maps(memoria.get("itens"), "memoriaCalculo.itens") : List.of();
        List<BigDecimal> fretes = ratear(produtos, decimalOuZero(memoria.get("totalFrete")));
        List<BigDecimal> seguros = ratear(produtos, decimalOuZero(memoria.get("totalSeguro")));
        List<BigDecimal> outros = ratear(produtos, decimalOuZero(memoria.get("totalOutrasDespesas")));
        for (Element atual : directs(inf, "det")) inf.removeChild(atual);
        for (int i = 0; i < produtos.size(); i++) {
            Map<String, Object> item = produtos.get(i);
            Map<String, Object> calculoItem = i < itensMemoria.size() ? itensMemoria.get(i) : Map.of();
            Map<String, Object> trib = tributacaoDoItem(item, calculoItem);
            Element det = (Element) modelo.cloneNode(true);
            det.setAttribute("nItem", String.valueOf(i + 1));
            Element prod = first(det, "prod");
            String codigo = limitar(texto(item, "codigo"), 60);
            set(prod, "cProd", valorOu(codigo, "ITEM" + (i + 1))); set(prod, "xProd", limitar(texto(item, "descricao"), 120));
            String gtin = digitos(texto(item, "gtin"));
            set(prod, "cEAN", gtin.isBlank() ? "SEM GTIN" : gtin); set(prod, "cEANTrib", gtin.isBlank() ? "SEM GTIN" : gtin);
            boolean servicoItem = "SERVICO".equalsIgnoreCase(texto(item, "tipo"));
            String ncmItem = digitos(texto(item, "ncm"));
            if (servicoItem && ncmItem.isBlank()) ncmItem = "00";
            set(prod, "NCM", ncmItem);
            set(prod, "CFOP", digitos(texto(item, "cfop")));
            String unidade = valorOu(texto(item, "unidade"), "UN").toUpperCase(Locale.ROOT);
            set(prod, "uCom", limitar(unidade, 6)); set(prod, "uTrib", limitar(unidade, 6));
            BigDecimal qtd = decimal(item.get("quantidade"), "quantidade");
            BigDecimal unit = decimal(item.get("valorUnitario"), "valorUnitario");
            BigDecimal desconto = decimalOuZero(item.get("desconto"));
            BigDecimal bruto = qtd.multiply(unit).setScale(2, RoundingMode.HALF_UP);
            set(prod, "qCom", qtd.setScale(4, RoundingMode.HALF_UP).toPlainString());
            set(prod, "vUnCom", unit.setScale(4, RoundingMode.HALF_UP).toPlainString());
            set(prod, "vProd", moeda(bruto)); set(prod, "qTrib", qtd.setScale(4, RoundingMode.HALF_UP).toPlainString());
            set(prod, "vUnTrib", unit.setScale(4, RoundingMode.HALF_UP).toPlainString());
            for (String tag : List.of("vFrete", "vSeg", "vDesc", "vOutro")) {
                Element antigo = direct(prod, tag);
                if (antigo != null) prod.removeChild(antigo);
            }
            Element indTot = direct(prod, "indTot");
            for (Map.Entry<String, BigDecimal> valor : List.of(
                    Map.entry("vFrete", fretes.get(i)), Map.entry("vSeg", seguros.get(i)),
                    Map.entry("vDesc", desconto), Map.entry("vOutro", outros.get(i))).stream()
                    .filter(e -> e.getValue().signum() > 0).toList()) {
                prod.insertBefore(element(prod.getOwnerDocument(), valor.getKey(), moeda(valor.getValue())), indTot);
            }
            Element imposto = first(det, "imposto");
            while (imposto.hasChildNodes()) imposto.removeChild(imposto.getFirstChild());
            if (calculoItem.get("ibptTotalSelecionado") != null) {
                BigDecimal vt = decimalOuZero(calculoItem.get("ibptTotalSelecionado")).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
                imposto.appendChild(element(imposto.getOwnerDocument(), "vTotTrib", moeda(vt)));
            }
            boolean servico = "SERVICO".equalsIgnoreCase(texto(item, "tipo"));
            if (!servico) {
                imposto.appendChild(criarIcms(imposto.getOwnerDocument(), trib, crt));
                imposto.appendChild(criarIpi(imposto.getOwnerDocument(), trib));
            } else {
                imposto.appendChild(criarIssqn(imposto.getOwnerDocument(), trib));
            }
            imposto.appendChild(criarPisCofins(imposto.getOwnerDocument(), trib, "PIS"));
            imposto.appendChild(criarPisCofins(imposto.getOwnerDocument(), trib, "COFINS"));
            if (!servico) {
                Element uf = criarIcmsUfDest(imposto.getOwnerDocument(), trib);
                if (uf != null) imposto.appendChild(uf);
            }
            Element ibsCbs = criarIbsCbs(imposto.getOwnerDocument(), trib);
            if (ibsCbs != null) imposto.appendChild(ibsCbs);
            inf.insertBefore(det, total);
        }
    }

    private Map<String, Object> tributacaoDoItem(Map<String, Object> item, Map<String, Object> calculoItem) {
        Map<String, Object> trib = mapOuVazio(calculoItem.get("tributacao"));
        return trib.isEmpty() ? item : trib;
    }

    private Element criarIcms(Document doc, Map<String, Object> t, String crt) {
        String cst = texto(t, "cstCsosn");
        String origem = texto(t, "origemMercadoria");
        boolean simples = "1".equals(crt) || "2".equals(crt);
        Element icms = doc.createElementNS(NS, "ICMS");
        Element grupo;
        if (simples) {
            switch (cst) {
                case "101", "201" -> {
                    boolean st = "201".equals(cst);
                    grupo = novoGrupo(doc, st ? "ICMSSN201" : "ICMSSN101", origem, "CSOSN", cst);
                    if (st) appendBlocoStSimples(grupo, t);
                    if (st) appendFcpSt(grupo, t);
                    append(grupo, "pCredSN", aliquota(t.get("aliquotaIcms")));
                    append(grupo, "vCredICMSSN", moeda(decimalOuZero(t.get("valorIcms"))));
                }
                case "202", "203" -> {
                    grupo = novoGrupo(doc, "ICMSSN202", origem, "CSOSN", cst);
                    appendBlocoStSimples(grupo, t);
                    appendFcpSt(grupo, t);
                }
                case "500" -> {
                    grupo = novoGrupo(doc, "ICMSSN500", origem, "CSOSN", cst);
                    appendBlocoRetido(grupo, t);
                    appendFcpStRetido(grupo, t);
                    appendBlocoEfetivo(grupo, t);
                }
                case "900" -> {
                    grupo = novoGrupo(doc, "ICMSSN900", origem, "CSOSN", cst);
                    boolean temProprio = positivo(t, "baseIcms") || positivo(t, "aliquotaIcms") || positivo(t, "valorIcms")
                            || !texto(t, "modalidadeBaseIcms").isBlank();
                    if (temProprio) {
                        append(grupo, "modBC", texto(t, "modalidadeBaseIcms"));
                        append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIcms"))));
                        if (positivo(t, "percentualReducaoIcms")) append(grupo, "pRedBC", aliquota(t.get("percentualReducaoIcms")));
                        append(grupo, "pICMS", aliquota(t.get("aliquotaIcms")));
                        append(grupo, "vICMS", moeda(decimalOuZero(t.get("valorIcms"))));
                    }
                    if (positivo(t, "baseIcmsSt") || positivo(t, "aliquotaIcmsSt") || positivo(t, "valorIcmsSt")
                            || !texto(t, "modalidadeBaseIcmsSt").isBlank()) {
                        appendBlocoStSimples(grupo, t);
                        appendFcpSt(grupo, t);
                    }
                    if (positivo(t, "aliquotaCreditoIcmsSimples") || positivo(t, "valorCreditoIcmsSimples")) {
                        append(grupo, "pCredSN", aliquota(t.get("aliquotaCreditoIcmsSimples")));
                        append(grupo, "vCredICMSSN", moeda(decimalOuZero(t.get("valorCreditoIcmsSimples"))));
                    }
                }
                case "102", "103", "300", "400" -> {
                    grupo = novoGrupo(doc, "ICMSSN102", origem, "CSOSN", cst);
                }
                default -> throw new IllegalArgumentException("CSOSN não suportado pelo motor: " + cst);
            }
        } else {
            switch (cst) {
                case "00" -> {
                    grupo = novoGrupo(doc, "ICMS00", origem, "CST", cst);
                    append(grupo, "modBC", texto(t, "modalidadeBaseIcms"));
                    append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIcms"))));
                    append(grupo, "pICMS", aliquota(t.get("aliquotaIcms")));
                    append(grupo, "vICMS", moeda(decimalOuZero(t.get("valorIcms"))));
                    if (positivo(t, "aliquotaFcp") || positivo(t, "valorFcp")) {
                        append(grupo, "pFCP", aliquota(t.get("aliquotaFcp")));
                        append(grupo, "vFCP", moeda(decimalOuZero(t.get("valorFcp"))));
                    }
                }
                case "10" -> {
                    grupo = novoGrupo(doc, "ICMS10", origem, "CST", cst);
                    append(grupo, "modBC", texto(t, "modalidadeBaseIcms"));
                    append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIcms"))));
                    append(grupo, "pICMS", aliquota(t.get("aliquotaIcms")));
                    append(grupo, "vICMS", moeda(decimalOuZero(t.get("valorIcms"))));
                    append(grupo, "vBCFCP", moeda(decimalOuZero(t.get("baseFcp"))));
                    append(grupo, "pFCP", aliquota(t.get("aliquotaFcp")));
                    append(grupo, "vFCP", moeda(decimalOuZero(t.get("valorFcp"))));
                    append(grupo, "modBCST", texto(t, "modalidadeBaseIcmsSt"));
                    appendMvaRedBcSt(grupo, t);
                    append(grupo, "vBCST", moeda(decimalOuZero(t.get("baseIcmsSt"))));
                    append(grupo, "pICMSST", aliquota(t.get("aliquotaIcmsSt")));
                    append(grupo, "vICMSST", moeda(decimalOuZero(t.get("valorIcmsSt"))));
                    appendFcpSt(grupo, t);
                    appendStDesoneracao(grupo, t);
                }
                case "20" -> {
                    grupo = novoGrupo(doc, "ICMS20", origem, "CST", cst);
                    append(grupo, "modBC", texto(t, "modalidadeBaseIcms"));
                    append(grupo, "pRedBC", aliquota(t.get("percentualReducaoIcms")));
                    append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIcms"))));
                    append(grupo, "pICMS", aliquota(t.get("aliquotaIcms")));
                    append(grupo, "vICMS", moeda(decimalOuZero(t.get("valorIcms"))));
                    append(grupo, "vBCFCP", moeda(decimalOuZero(t.get("baseFcp"))));
                    append(grupo, "pFCP", aliquota(t.get("aliquotaFcp")));
                    append(grupo, "vFCP", moeda(decimalOuZero(t.get("valorFcp"))));
                    appendDesoneracao(grupo, t);
                }
                case "40", "41", "50" -> {
                    if ("41".equals(cst) && booleano(t, "usarIcmsStDestino")) {
                        grupo = criarGrupoIcmsSt(doc, t, origem, cst);
                    } else {
                        grupo = novoGrupo(doc, "ICMS40", origem, "CST", cst);
                        appendDesoneracao(grupo, t);
                    }
                }
                case "51" -> {
                    grupo = novoGrupo(doc, "ICMS51", origem, "CST", cst);
                    if (!texto(t, "modalidadeBaseIcms").isBlank()) append(grupo, "modBC", texto(t, "modalidadeBaseIcms"));
                    if (positivo(t, "percentualReducaoIcms")) append(grupo, "pRedBC", aliquota(t.get("percentualReducaoIcms")));
                    if (!texto(t, "codigoBeneficioFiscalRbc").isBlank()) append(grupo, "cBenefRBC", texto(t, "codigoBeneficioFiscalRbc"));
                    if (positivo(t, "baseIcms")) append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIcms"))));
                    if (positivo(t, "aliquotaIcms")) append(grupo, "pICMS", aliquota(t.get("aliquotaIcms")));
                    appendDiferimento(grupo, t);
                    if (positivo(t, "valorIcms")) append(grupo, "vICMS", moeda(decimalOuZero(t.get("valorIcms"))));
                    appendFcpProprio(grupo, t);
                    appendFcpDiferimento(grupo, t);
                }
                case "53" -> {
                    grupo = novoGrupo(doc, "ICMS53", origem, "CST", cst);
                    appendSePositivo(grupo, "qBCMono", t, "qbcMono", true);
                    appendSePositivo(grupo, "adRemICMS", t, "aliquotaAdRemIcms", false);
                    appendSePositivo(grupo, "vICMSMonoOp", t, "valorIcmsMonoOperacao", false);
                    appendSePositivo(grupo, "pDif", t, "percentualDiferimentoMono", true);
                    appendSePositivo(grupo, "vICMSMonoDif", t, "valorIcmsMonoDiferido", false);
                    appendSePositivo(grupo, "vICMSMono", t, "valorIcmsMono", false);
                    appendSePositivo(grupo, "qBCMonoDif", t, "qbcMonoDif", true);
                    appendSePositivo(grupo, "adRemICMSDif", t, "aliquotaAdRemIcmsDif", false);
                }
                case "60" -> {
                    if (booleano(t, "usarIcmsStDestino")) {
                        grupo = criarGrupoIcmsSt(doc, t, origem, cst);
                    } else {
                        grupo = novoGrupo(doc, "ICMS60", origem, "CST", cst);
                        appendBlocoRetido(grupo, t);
                        appendFcpStRetido(grupo, t);
                        appendBlocoEfetivo(grupo, t);
                    }
                }
                case "61" -> {
                    grupo = novoGrupo(doc, "ICMS61", origem, "CST", cst);
                    appendSePositivo(grupo, "qBCMonoRet", t, "qbcMonoRet", true);
                    appendSePositivo(grupo, "adRemICMSRet", t, "aliquotaAdRemIcmsRet", false);
                    appendSePositivo(grupo, "vICMSMonoRet", t, "valorIcmsMonoRet", false);
                }
                case "70" -> {
                    grupo = novoGrupo(doc, "ICMS70", origem, "CST", cst);
                    append(grupo, "modBC", texto(t, "modalidadeBaseIcms"));
                    append(grupo, "pRedBC", aliquota(t.get("percentualReducaoIcms")));
                    append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIcms"))));
                    append(grupo, "pICMS", aliquota(t.get("aliquotaIcms")));
                    append(grupo, "vICMS", moeda(decimalOuZero(t.get("valorIcms"))));
                    append(grupo, "vBCFCP", moeda(decimalOuZero(t.get("baseFcp"))));
                    append(grupo, "pFCP", aliquota(t.get("aliquotaFcp")));
                    append(grupo, "vFCP", moeda(decimalOuZero(t.get("valorFcp"))));
                    append(grupo, "modBCST", texto(t, "modalidadeBaseIcmsSt"));
                    appendMvaRedBcSt(grupo, t);
                    append(grupo, "vBCST", moeda(decimalOuZero(t.get("baseIcmsSt"))));
                    append(grupo, "pICMSST", aliquota(t.get("aliquotaIcmsSt")));
                    append(grupo, "vICMSST", moeda(decimalOuZero(t.get("valorIcmsSt"))));
                    appendFcpSt(grupo, t);
                    appendDesoneracao(grupo, t);
                    appendStDesoneracao(grupo, t);
                }
                case "90" -> {
                    grupo = novoGrupo(doc, "ICMS90", origem, "CST", cst);
                    if (temProprioIcms90(t)) {
                        append(grupo, "modBC", texto(t, "modalidadeBaseIcms"));
                        append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIcms"))));
                        if (positivo(t, "percentualReducaoIcms")) append(grupo, "pRedBC", aliquota(t.get("percentualReducaoIcms")));
                        if (!texto(t, "codigoBeneficioFiscalRbc").isBlank()) append(grupo, "cBenefRBC", texto(t, "codigoBeneficioFiscalRbc"));
                        append(grupo, "pICMS", aliquota(t.get("aliquotaIcms")));
                        appendDiferimento(grupo, t);
                        append(grupo, "vICMS", moeda(decimalOuZero(t.get("valorIcms"))));
                        appendFcpProprio(grupo, t);
                        appendFcpDiferimento(grupo, t);
                    }
                    if (temStIcms90(t)) {
                        append(grupo, "modBCST", texto(t, "modalidadeBaseIcmsSt"));
                        appendMvaRedBcSt(grupo, t);
                        append(grupo, "vBCST", moeda(decimalOuZero(t.get("baseIcmsSt"))));
                        append(grupo, "pICMSST", aliquota(t.get("aliquotaIcmsSt")));
                        append(grupo, "vICMSST", moeda(decimalOuZero(t.get("valorIcmsSt"))));
                        appendFcpSt(grupo, t);
                    }
                    appendDesoneracao(grupo, t);
                    appendStDesoneracao(grupo, t);
                }
                case "02", "15" -> {
                    boolean retencao = "15".equals(cst);
                    grupo = novoGrupo(doc, retencao ? "ICMS15" : "ICMS02", origem, "CST", cst);
                    appendSePositivo(grupo, "qBCMono", t, "qbcMono", true);
                    append(grupo, "adRemICMS", aliquota(t.get("aliquotaAdRemIcms")));
                    append(grupo, "vICMSMono", moeda(decimalOuZero(t.get("valorIcmsMono"))));
                    if (retencao) {
                        appendSePositivo(grupo, "qBCMonoReten", t, "qbcMonoReten", true);
                        append(grupo, "adRemICMSReten", aliquota(t.get("aliquotaAdRemIcmsReten")));
                        append(grupo, "vICMSMonoReten", moeda(decimalOuZero(t.get("valorIcmsMonoReten"))));
                        if (positivo(t, "percentualReducaoAdRem") || !texto(t, "motivoReducaoAdRem").isBlank()) {
                            append(grupo, "pRedAdRem", moeda(decimalOuZero(t.get("percentualReducaoAdRem"))));
                            append(grupo, "motRedAdRem", texto(t, "motivoReducaoAdRem"));
                        }
                    }
                }
                default -> throw new IllegalArgumentException("CST de ICMS não suportado pelo motor: " + cst);
            }
        }
        icms.appendChild(grupo);
        return icms;
    }

    private Element novoGrupo(Document doc, String tag, String origem, String campoCst, String cst) {
        Element grupo = doc.createElementNS(NS, tag);
        append(grupo, "orig", origem);
        append(grupo, campoCst, cst);
        return grupo;
    }

    private void appendBlocoStSimples(Element grupo, Map<String, Object> t) {
        append(grupo, "modBCST", texto(t, "modalidadeBaseIcmsSt"));
        appendMvaRedBcSt(grupo, t);
        append(grupo, "vBCST", moeda(decimalOuZero(t.get("baseIcmsSt"))));
        append(grupo, "pICMSST", aliquota(t.get("aliquotaIcmsSt")));
        append(grupo, "vICMSST", moeda(decimalOuZero(t.get("valorIcmsSt"))));
    }

    private void appendMvaRedBcSt(Element grupo, Map<String, Object> t) {
        if (positivo(t, "mvaSt")) append(grupo, "pMVAST", aliquota(t.get("mvaSt")));
        if (positivo(t, "percentualReducaoBcSt")) append(grupo, "pRedBCST", aliquota(t.get("percentualReducaoBcSt")));
    }

    private void appendFcpSt(Element grupo, Map<String, Object> t) {
        if (positivo(t, "baseFcpSt") || positivo(t, "aliquotaFcpSt") || positivo(t, "valorFcpSt")) {
            append(grupo, "vBCFCPST", moeda(decimalOuZero(t.get("baseFcpSt"))));
            append(grupo, "pFCPST", aliquota(t.get("aliquotaFcpSt")));
            append(grupo, "vFCPST", moeda(decimalOuZero(t.get("valorFcpSt"))));
        }
    }

    private void appendFcpStRetido(Element grupo, Map<String, Object> t) {
        if (positivo(t, "baseFcpStRetido") || positivo(t, "aliquotaFcpStRetido") || positivo(t, "valorFcpStRetido")) {
            append(grupo, "vBCFCPSTRet", moeda(decimalOuZero(t.get("baseFcpStRetido"))));
            append(grupo, "pFCPSTRet", aliquota(t.get("aliquotaFcpStRetido")));
            append(grupo, "vFCPSTRet", moeda(decimalOuZero(t.get("valorFcpStRetido"))));
        }
    }

    private void appendBlocoRetido(Element grupo, Map<String, Object> t) {
        boolean tem = positivo(t, "baseIcmsStRetido") || positivo(t, "aliquotaIcmsStRetido")
                || positivo(t, "valorIcmsSubstituto") || positivo(t, "valorIcmsStRetido");
        if (!tem) return;
        append(grupo, "vBCSTRet", moeda(decimalOuZero(t.get("baseIcmsStRetido"))));
        append(grupo, "pST", aliquota(t.get("aliquotaIcmsStRetido")));
        if (positivo(t, "valorIcmsSubstituto")) append(grupo, "vICMSSubstituto", moeda(decimalOuZero(t.get("valorIcmsSubstituto"))));
        append(grupo, "vICMSSTRet", moeda(decimalOuZero(t.get("valorIcmsStRetido"))));
    }

    private void appendBlocoEfetivo(Element grupo, Map<String, Object> t) {
        boolean tem = positivo(t, "percentualReducaoBcEfetivo") || positivo(t, "baseIcmsEfetivo")
                || positivo(t, "aliquotaIcmsEfetivo") || positivo(t, "valorIcmsEfetivo");
        if (!tem) return;
        append(grupo, "pRedBCEfet", aliquota(t.get("percentualReducaoBcEfetivo")));
        append(grupo, "vBCEfet", moeda(decimalOuZero(t.get("baseIcmsEfetivo"))));
        append(grupo, "pICMSEfet", aliquota(t.get("aliquotaIcmsEfetivo")));
        append(grupo, "vICMSEfet", moeda(decimalOuZero(t.get("valorIcmsEfetivo"))));
    }

    private Element criarGrupoIcmsSt(Document doc, Map<String, Object> t, String origem, String cst) {
        Element grupo = novoGrupo(doc, "ICMSST", origem, "CST", cst);
        appendBlocoRetido(grupo, t);
        appendFcpStRetido(grupo, t);
        append(grupo, "vBCSTDest", moeda(decimalOuZero(t.get("baseIcmsStDestino"))));
        append(grupo, "vICMSSTDest", moeda(decimalOuZero(t.get("valorIcmsStDestino"))));
        appendBlocoEfetivo(grupo, t);
        return grupo;
    }

    private void appendFcpProprio(Element grupo, Map<String, Object> t) {
        if (positivo(t, "baseFcp") || positivo(t, "aliquotaFcp") || positivo(t, "valorFcp")) {
            append(grupo, "vBCFCP", moeda(decimalOuZero(t.get("baseFcp"))));
            append(grupo, "pFCP", aliquota(t.get("aliquotaFcp")));
            append(grupo, "vFCP", moeda(decimalOuZero(t.get("valorFcp"))));
        }
    }

    private void appendFcpDiferimento(Element grupo, Map<String, Object> t) {
        if (positivo(t, "percentualFcpDiferimento") || positivo(t, "valorFcpDiferido") || positivo(t, "valorFcpEfetivo")) {
            append(grupo, "pFCPDif", aliquota(t.get("percentualFcpDiferimento")));
            append(grupo, "vFCPDif", moeda(decimalOuZero(t.get("valorFcpDiferido"))));
            if (positivo(t, "valorFcpEfetivo")) append(grupo, "vFCPEfet", moeda(decimalOuZero(t.get("valorFcpEfetivo"))));
        }
    }

    private void appendDiferimento(Element grupo, Map<String, Object> t) {
        if (positivo(t, "valorIcmsOperacao") || positivo(t, "percentualDiferimento") || positivo(t, "valorIcmsDiferido")) {
            append(grupo, "vICMSOp", moeda(decimalOuZero(t.get("valorIcmsOperacao"))));
            append(grupo, "pDif", aliquota(t.get("percentualDiferimento")));
            append(grupo, "vICMSDif", moeda(decimalOuZero(t.get("valorIcmsDiferido"))));
        }
    }

    private void appendDesoneracao(Element grupo, Map<String, Object> t) {
        if (positivo(t, "valorIcmsDesonerado") || !texto(t, "motivoDesoneracaoIcms").isBlank()) {
            append(grupo, "vICMSDeson", moeda(decimalOuZero(t.get("valorIcmsDesonerado"))));
            append(grupo, "motDesICMS", texto(t, "motivoDesoneracaoIcms"));
            if (!texto(t, "indicadorDeduzDeson").isBlank()) append(grupo, "indDeduzDeson", texto(t, "indicadorDeduzDeson"));
        }
    }

    private void appendStDesoneracao(Element grupo, Map<String, Object> t) {
        if (positivo(t, "valorIcmsStDesonerado") || !texto(t, "motivoDesoneracaoIcmsSt").isBlank()) {
            append(grupo, "vICMSSTDeson", moeda(decimalOuZero(t.get("valorIcmsStDesonerado"))));
            append(grupo, "motDesICMSST", texto(t, "motivoDesoneracaoIcmsSt"));
        }
    }

    private boolean temProprioIcms90(Map<String, Object> t) {
        return positivo(t, "baseIcms") || positivo(t, "aliquotaIcms") || positivo(t, "valorIcms")
                || !texto(t, "modalidadeBaseIcms").isBlank();
    }

    private boolean temStIcms90(Map<String, Object> t) {
        return positivo(t, "baseIcmsSt") || positivo(t, "aliquotaIcmsSt") || positivo(t, "valorIcmsSt")
                || !texto(t, "modalidadeBaseIcmsSt").isBlank();
    }

    private Element criarIcmsUfDest(Document doc, Map<String, Object> t) {
        boolean tem = booleano(t, "usaDifal") || positivo(t, "baseIcmsUfDest") || positivo(t, "valorIcmsUfDest")
                || positivo(t, "valorIcmsUfRemetente") || positivo(t, "baseFcpUfDest")
                || positivo(t, "valorFcpUfDest") || positivo(t, "aliquotaFcpUfDest");
        if (!tem) return null;
        Element grupo = doc.createElementNS(NS, "ICMSUFDest");
        append(grupo, "vBCUFDest", moeda(decimalOuZero(t.get("baseIcmsUfDest"))));
        boolean temFcp = positivo(t, "baseFcpUfDest") || positivo(t, "aliquotaFcpUfDest") || positivo(t, "valorFcpUfDest");
        if (temFcp) {
            append(grupo, "vBCFCPUFDest", moeda(decimalOuZero(t.get("baseFcpUfDest"))));
            append(grupo, "pFCPUFDest", aliquota(t.get("aliquotaFcpUfDest")));
        }
        append(grupo, "pICMSUFDest", aliquota(t.get("aliquotaIcmsUfDest")));
        append(grupo, "pICMSInter", moeda(decimalOuZero(t.get("aliquotaIcmsInterestadual"))));
        append(grupo, "pICMSInterPart", aliquota(t.get("percentualPartilhaIcms")));
        if (temFcp) append(grupo, "vFCPUFDest", moeda(decimalOuZero(t.get("valorFcpUfDest"))));
        append(grupo, "vICMSUFDest", moeda(decimalOuZero(t.get("valorIcmsUfDest"))));
        append(grupo, "vICMSUFRemet", moeda(decimalOuZero(t.get("valorIcmsUfRemetente"))));
        return grupo;
    }

    private Element criarIbsCbs(Document doc, Map<String, Object> t) {
        boolean tem = booleano(t, "usaIbsCbs") || !texto(t, "cstIbsCbs").isBlank()
                || !texto(t, "cClassTrib").isBlank() || positivo(t, "baseIbsCbs")
                || positivo(t, "valorIbs") || positivo(t, "valorCbs")
                || positivo(t, "valorCreditoPresumidoIbs") || positivo(t, "valorCreditoPresumidoCbs")
                || positivo(t, "valorTransferenciaCreditoIbs") || positivo(t, "valorTransferenciaCreditoCbs")
                || positivo(t, "valorAjusteIbs") || positivo(t, "valorAjusteCbs")
                || positivo(t, "valorEstornoCreditoIbs") || positivo(t, "valorEstornoCreditoCbs");
        if (!tem) return null;
        Element ibs = doc.createElementNS(NS, "IBSCBS");
        append(ibs, "CST", texto(t, "cstIbsCbs"));
        append(ibs, "cClassTrib", texto(t, "cClassTrib"));
        if ("1".equals(texto(t, "indicadorDoacao"))) append(ibs, "indDoacao", "1");

        boolean transferencia = booleano(t, "usarIbsCbsTransferencia")
                || positivo(t, "valorTransferenciaCreditoIbs") || positivo(t, "valorTransferenciaCreditoCbs");
        boolean ajuste = booleano(t, "usarIbsCbsAjuste") || positivo(t, "valorAjusteIbs")
                || positivo(t, "valorAjusteCbs") || !texto(t, "competenciaAjusteIbsCbs").isBlank();
        if (transferencia) {
            Element g = doc.createElementNS(NS, "gTransfCred");
            append(g, "vIBS", moeda(decimalOuZero(t.get("valorTransferenciaCreditoIbs"))));
            append(g, "vCBS", moeda(decimalOuZero(t.get("valorTransferenciaCreditoCbs"))));
            ibs.appendChild(g);
        } else if (ajuste) {
            String competencia = texto(t, "competenciaAjusteIbsCbs");
            exigir(competencia.matches("[0-9]{4}-(0[1-9]|1[0-2])"), "Competência do ajuste IBS/CBS deve estar em AAAA-MM");
            Element g = doc.createElementNS(NS, "gAjusteCompet");
            append(g, "competApur", competencia);
            append(g, "vIBS", moeda(decimalOuZero(t.get("valorAjusteIbs"))));
            append(g, "vCBS", moeda(decimalOuZero(t.get("valorAjusteCbs"))));
            ibs.appendChild(g);
        } else {
            Element g = doc.createElementNS(NS, "gIBSCBS");
            append(g, "vBC", moeda(decimalOuZero(t.get("baseIbsCbs"))));
            appendComponenteIbsCbs(doc, g, t, "IbsUf", "gIBSUF", "pIBSUF", "vIBSUF");
            appendComponenteIbsCbs(doc, g, t, "IbsMun", "gIBSMun", "pIBSMun", "vIBSMun");
            append(g, "vIBS", moeda(decimalOuZero(t.get("valorIbs"))));
            appendComponenteIbsCbs(doc, g, t, "Cbs", "gCBS", "pCBS", "vCBS");
            ibs.appendChild(g);
        }

        if (booleano(t, "usarIbsCbsEstorno") || positivo(t, "valorEstornoCreditoIbs") || positivo(t, "valorEstornoCreditoCbs")) {
            Element g = doc.createElementNS(NS, "gEstornoCred");
            append(g, "vIBSEstCred", moeda(decimalOuZero(t.get("valorEstornoCreditoIbs"))));
            append(g, "vCBSEstCred", moeda(decimalOuZero(t.get("valorEstornoCreditoCbs"))));
            ibs.appendChild(g);
        }

        boolean temCredito = booleano(t, "usaCreditoPresumidoIbsCbs")
                || !texto(t, "codigoCreditoPresumido").isBlank()
                || positivo(t, "baseCreditoPresumidoIbsCbs")
                || positivo(t, "percentualCreditoPresumidoIbs") || positivo(t, "percentualCreditoPresumidoCbs")
                || positivo(t, "valorCreditoPresumidoIbs") || positivo(t, "valorCreditoPresumidoCbs");
        if (temCredito) {
            Element g = doc.createElementNS(NS, "gCredPresOper");
            append(g, "vBCCredPres", moeda(decimalOuZero(t.get("baseCreditoPresumidoIbsCbs"))));
            append(g, "cCredPres", texto(t, "codigoCreditoPresumido"));
            if (positivo(t, "percentualCreditoPresumidoIbs") || positivo(t, "valorCreditoPresumidoIbs")) {
                Element gc = doc.createElementNS(NS, "gIBSCredPres");
                append(gc, "pCredPres", aliquota(t.get("percentualCreditoPresumidoIbs")));
                append(gc, "vCredPres", moeda(decimalOuZero(t.get("valorCreditoPresumidoIbs"))));
                g.appendChild(gc);
            }
            if (positivo(t, "percentualCreditoPresumidoCbs") || positivo(t, "valorCreditoPresumidoCbs")) {
                Element gc = doc.createElementNS(NS, "gCBSCredPres");
                append(gc, "pCredPres", aliquota(t.get("percentualCreditoPresumidoCbs")));
                append(gc, "vCredPres", moeda(decimalOuZero(t.get("valorCreditoPresumidoCbs"))));
                g.appendChild(gc);
            }
            ibs.appendChild(g);
        }
        return ibs;
    }

    private void appendComponenteIbsCbs(Document doc, Element parent, Map<String, Object> t,
                                        String sufixo, String tag, String tagAliquota, String tagValor) {
        Element g = doc.createElementNS(NS, tag);
        append(g, tagAliquota, aliquota(t.get("aliquota" + sufixo)));
        if (positivo(t, "percentualDiferimento" + sufixo) || positivo(t, "valorDiferimento" + sufixo)) {
            Element d = doc.createElementNS(NS, "gDif");
            append(d, "pDif", aliquota(t.get("percentualDiferimento" + sufixo)));
            append(d, "vDif", moeda(decimalOuZero(t.get("valorDiferimento" + sufixo))));
            g.appendChild(d);
        }
        if (positivo(t, "valorDevolucao" + sufixo) || positivo(t, "percentualDevolucao" + sufixo)) {
            Element d = doc.createElementNS(NS, "gDevTrib");
            if (positivo(t, "percentualDevolucao" + sufixo)) append(d, "pDevTrib", aliquota(t.get("percentualDevolucao" + sufixo)));
            append(d, "vDevTrib", moeda(decimalOuZero(t.get("valorDevolucao" + sufixo))));
            g.appendChild(d);
        }
        if (positivo(t, "percentualReducao" + sufixo) || positivo(t, "percentualAliquotaEfetiva" + sufixo)) {
            Element d = doc.createElementNS(NS, "gRed");
            append(d, "pRedAliq", aliquota(t.get("percentualReducao" + sufixo)));
            append(d, "pAliqEfet", aliquota(t.get("percentualAliquotaEfetiva" + sufixo)));
            g.appendChild(d);
        }
        append(g, tagValor, moeda(decimalOuZero(t.get("valor" + sufixo))));
        parent.appendChild(g);
    }

    private void appendSePositivo(Element grupo, String tag, Map<String, Object> t, String campo, boolean quantidade) {
        BigDecimal valor = decimalOuZero(t.get(campo));
        if (valor.signum() <= 0) return;
        append(grupo, tag, quantidade
                ? valor.setScale(4, RoundingMode.HALF_UP).toPlainString()
                : (tag.startsWith("adRem") || "pDif".equals(tag) ? aliquota(valor) : moeda(valor)));
    }

    private boolean positivo(Map<String, Object> t, String campo) {
        return decimalOuZero(t.get(campo)).signum() > 0;
    }

    private boolean booleano(Map<String, Object> t, String campo) {
        Object v = t.get(campo);
        return v instanceof Boolean b ? b : "true".equalsIgnoreCase(String.valueOf(v));
    }

    private Element criarIpi(Document doc, Map<String, Object> t) {
        Element ipi = doc.createElementNS(NS, "IPI");
        String cst = texto(t, "cstIpi");
        append(ipi, "cEnq", valorOu(digitos(texto(t, "enquadramentoIpi")), "999"));
        if (CST_IPI_TRIBUTADO.contains(cst)) {
            Element grupo = doc.createElementNS(NS, "IPITrib");
            append(grupo, "CST", cst);
            append(grupo, "vBC", moeda(decimalOuZero(t.get("baseIpi"))));
            append(grupo, "pIPI", aliquota(t.get("aliquotaIpi")));
            append(grupo, "vIPI", moeda(decimalOuZero(t.get("valorIpi"))));
            ipi.appendChild(grupo);
        } else if (CST_IPI_NAO_TRIBUTADO.contains(cst)) {
            Element grupo = doc.createElementNS(NS, "IPINT");
            append(grupo, "CST", cst);
            ipi.appendChild(grupo);
        } else {
            throw new IllegalArgumentException("CST de IPI não suportado pelo motor: " + cst);
        }
        return ipi;
    }

    private Element criarPisCofins(Document doc, Map<String, Object> t, String tipo) {
        boolean pis = "PIS".equals(tipo);
        String cst = texto(t, pis ? "cstPis" : "cstCofins");
        Element grupo;
        if (CST_PIS_NAO_TRIBUTADO.contains(cst)) {
            grupo = doc.createElementNS(NS, pis ? "PISNT" : "COFINSNT");
            append(grupo, "CST", cst);
        } else if (CST_PIS_ALIQUOTA.contains(cst)) {
            grupo = doc.createElementNS(NS, pis ? "PISAliq" : "COFINSAliq");
            append(grupo, "CST", cst);
            append(grupo, "vBC", moeda(decimalOuZero(t.get(pis ? "basePis" : "baseCofins"))));
            append(grupo, "p" + tipo, aliquota(t.get(pis ? "aliquotaPis" : "aliquotaCofins")));
            append(grupo, "v" + tipo, moeda(decimalOuZero(t.get(pis ? "valorPis" : "valorCofins"))));
        } else {
            grupo = doc.createElementNS(NS, pis ? "PISOutr" : "COFINSOutr");
            append(grupo, "CST", cst);
            append(grupo, "vBC", moeda(decimalOuZero(t.get(pis ? "basePis" : "baseCofins"))));
            append(grupo, "p" + tipo, aliquota(t.get(pis ? "aliquotaPis" : "aliquotaCofins")));
            append(grupo, "v" + tipo, moeda(decimalOuZero(t.get(pis ? "valorPis" : "valorCofins"))));
        }
        Element wrapper = doc.createElementNS(NS, pis ? "PIS" : "COFINS");
        wrapper.appendChild(grupo);
        return wrapper;
    }

    private Element criarIssqn(Document doc, Map<String, Object> t) {
        Map<String, Object> iss = mapOuVazio(t.get("issqn"));
        exigir(!iss.isEmpty(), "Item de serviço sem os dados de ISSQN validados pelo backend");
        Element g = doc.createElementNS(NS, "ISSQN");
        append(g, "vBC", moeda(decimalOuZero(iss.get("vBC"))));
        append(g, "vAliq", aliquota(iss.get("vAliq")));
        append(g, "vISSQN", moeda(decimalOuZero(iss.get("vISSQN"))));
        append(g, "cMunFG", texto(iss, "cMunFG"));
        append(g, "cListServ", texto(iss, "cListServ"));
        if (decimalOuZero(iss.get("vDeducao")).signum() > 0) append(g, "vDeducao", moeda(decimalOuZero(iss.get("vDeducao"))));
        if (decimalOuZero(iss.get("vOutro")).signum() > 0) append(g, "vOutro", moeda(decimalOuZero(iss.get("vOutro"))));
        if (decimalOuZero(iss.get("vDescIncond")).signum() > 0) append(g, "vDescIncond", moeda(decimalOuZero(iss.get("vDescIncond"))));
        if (decimalOuZero(iss.get("vDescCond")).signum() > 0) append(g, "vDescCond", moeda(decimalOuZero(iss.get("vDescCond"))));
        if (decimalOuZero(iss.get("vISSRet")).signum() > 0) append(g, "vISSRet", moeda(decimalOuZero(iss.get("vISSRet"))));
        append(g, "indISS", texto(iss, "indISS"));
        if (!texto(iss, "cServico").isBlank()) append(g, "cServico", limitar(texto(iss, "cServico"), 20));
        if (!texto(iss, "cMun").isBlank()) append(g, "cMun", texto(iss, "cMun"));
        if (!texto(iss, "cPais").isBlank()) append(g, "cPais", texto(iss, "cPais"));
        if (!texto(iss, "nProcesso").isBlank()) append(g, "nProcesso", limitar(texto(iss, "nProcesso"), 30));
        append(g, "indIncentivo", texto(iss, "indIncentivo"));
        return g;
    }

    private void append(Element parent, String nome, String valor) {
        parent.appendChild(element(parent.getOwnerDocument(), nome, valor == null ? "" : valor));
    }

    private List<BigDecimal> ratear(List<Map<String, Object>> produtos, BigDecimal total) {
        List<BigDecimal> liquidos = new ArrayList<>();
        BigDecimal soma = BigDecimal.ZERO;
        for (Map<String, Object> item : produtos) {
            BigDecimal liquido = decimal(item.get("quantidade"), "quantidade")
                    .multiply(decimal(item.get("valorUnitario"), "valorUnitario"))
                    .subtract(decimalOuZero(item.get("desconto")))
                    .setScale(2, RoundingMode.HALF_UP);
            liquidos.add(liquido);
            soma = soma.add(liquido);
        }
        List<BigDecimal> valores = new ArrayList<>();
        BigDecimal alocado = BigDecimal.ZERO.setScale(2);
        BigDecimal totalNormalizado = total.setScale(2, RoundingMode.HALF_UP);
        for (int i = 0; i < liquidos.size(); i++) {
            BigDecimal valor;
            if (totalNormalizado.signum() == 0) valor = BigDecimal.ZERO.setScale(2);
            else if (i == liquidos.size() - 1) valor = totalNormalizado.subtract(alocado);
            else if (soma.signum() > 0) valor = totalNormalizado.multiply(liquidos.get(i)).divide(soma, 2, RoundingMode.HALF_UP);
            else valor = BigDecimal.ZERO.setScale(2);
            valor = valor.setScale(2, RoundingMode.HALF_UP);
            valores.add(valor);
            alocado = alocado.add(valor);
        }
        return valores;
    }

    private BigDecimal preencherTotais(Element inf, List<Map<String, Object>> produtos,
                                       Map<String, Object> memoria, String crt) {
        List<Map<String, Object>> itensMemoria = memoria.get("itens") instanceof List<?>
                ? maps(memoria.get("itens"), "memoriaCalculo.itens") : List.of();
        BigDecimal vProd = BigDecimal.ZERO, vDesc = BigDecimal.ZERO, vIPI = BigDecimal.ZERO;
        BigDecimal vBC = BigDecimal.ZERO, vICMS = BigDecimal.ZERO, vST = BigDecimal.ZERO, vFCP = BigDecimal.ZERO;
        BigDecimal vBCST = BigDecimal.ZERO, vFCPST = BigDecimal.ZERO;
        BigDecimal vPIS = BigDecimal.ZERO, vCOFINS = BigDecimal.ZERO, vTotTrib = BigDecimal.ZERO;
        boolean temIbsCbs = false;
        boolean simples = "1".equals(crt) || "2".equals(crt);
        for (int i = 0; i < produtos.size(); i++) {
            Map<String, Object> item = produtos.get(i);
            Map<String, Object> calculoItem = i < itensMemoria.size() ? itensMemoria.get(i) : Map.of();
            Map<String, Object> t = tributacaoDoItem(item, calculoItem);
            vProd = vProd.add(decimal(item.get("quantidade"), "quantidade")
                    .multiply(decimal(item.get("valorUnitario"), "valorUnitario")).setScale(2, RoundingMode.HALF_UP));
            vDesc = vDesc.add(decimalOuZero(item.get("desconto")));
            vIPI = vIPI.add(decimalOuZero(t.get("valorIpi")));
            String cst = texto(t, "cstCsosn");
            boolean icmsProprio = flag(t, "icmsProprio")
                    || (!simples && CST_ICMS_COM_BASE.contains(cst)) || (simples && "900".equals(cst));
            boolean usaIcmsSt = flag(t, "usaIcmsSt") || (simples ? CSOSN_COM_ST.contains(cst) : CST_ICMS_COM_ST.contains(cst));
            if (simples && "900".equals(cst) && (positivo(t, "baseIcmsSt") || positivo(t, "aliquotaIcmsSt") || positivo(t, "valorIcmsSt"))) usaIcmsSt = true;
            if (!simples && "90".equals(cst) && (positivo(t, "baseIcmsSt") || positivo(t, "aliquotaIcmsSt") || positivo(t, "valorIcmsSt"))) usaIcmsSt = true;
            boolean usaFcp = flag(t, "usaFcp") || (!simples && (CST_ICMS_COM_FCP.contains(cst) || "51".equals(cst) || "90".equals(cst)));
            if (icmsProprio) { vBC = vBC.add(decimalOuZero(t.get("baseIcms"))); vICMS = vICMS.add(decimalOuZero(t.get("valorIcms"))); }
            if (usaIcmsSt) {
                vBCST = vBCST.add(decimalOuZero(t.get("baseIcmsSt")));
                vST = vST.add(decimalOuZero(t.get("valorIcmsSt")));
            }
            if (usaFcp) vFCP = vFCP.add(decimalOuZero(t.get("valorFcp")));
            if (flag(t, "usaFcpSt") || positivo(t, "valorFcpSt")) vFCPST = vFCPST.add(decimalOuZero(t.get("valorFcpSt")));
            vPIS = vPIS.add(decimalOuZero(t.get("valorPis")));
            vCOFINS = vCOFINS.add(decimalOuZero(t.get("valorCofins")));
            vTotTrib = vTotTrib.add(decimalOuZero(calculoItem.get("ibptTotalSelecionado")));
            temIbsCbs |= flag(t, "usaIbsCbs") || !texto(t, "cstIbsCbs").isBlank() || !texto(t, "cClassTrib").isBlank();
        }
        BigDecimal vFrete = decimalOuZero(memoria.get("totalFrete"));
        BigDecimal vSeg = decimalOuZero(memoria.get("totalSeguro"));
        BigDecimal vOutro = decimalOuZero(memoria.get("totalOutrasDespesas"));
        vBC = totalMemoria(memoria, "totalBaseIcms", vBC);
        vICMS = totalMemoria(memoria, "totalIcms", vICMS);
        vST = totalMemoria(memoria, "totalIcmsSt", vST);
        vBCST = totalMemoria(memoria, "totalBaseIcmsSt", vBCST);
        vFCP = totalMemoria(memoria, "totalFcp", vFCP);
        vFCPST = totalMemoria(memoria, "totalFcpSt", vFCPST);
        vPIS = totalMemoria(memoria, "totalPis", vPIS);
        vCOFINS = totalMemoria(memoria, "totalCofins", vCOFINS);
        BigDecimal vICMSDeson = decimalOuZero(memoria.get("totalIcmsDesonerado"));
        BigDecimal vICMSDesonDeduzido = decimalOuZero(memoria.get("totalIcmsDesoneradoDeduzido"));
        BigDecimal vFcpUfDest = decimalOuZero(memoria.get("totalFcpUfDest"));
        BigDecimal vIcmsUfDest = decimalOuZero(memoria.get("totalIcmsUfDest"));
        BigDecimal vIcmsUfRemet = decimalOuZero(memoria.get("totalIcmsUfRemet"));
        BigDecimal vFCPSTRet = decimalOuZero(memoria.get("totalFcpStRetido"));
        BigDecimal vNFCalculado = vProd.subtract(vDesc).add(vFrete).add(vSeg).add(vOutro).add(vST).add(vFCP)
                .add(vFCPST).add(vIPI).subtract(vICMSDesonDeduzido).setScale(2, RoundingMode.HALF_UP);
        BigDecimal vNF = memoria.get("totalNfe") == null ? vNFCalculado : decimalOuZero(memoria.get("totalNfe"));
        Element total = direct(inf, "total");
        Element icmsTot = first(total, "ICMSTot");
        while (icmsTot.hasChildNodes()) icmsTot.removeChild(icmsTot.getFirstChild());
        append(icmsTot, "vBC", moeda(vBC));
        append(icmsTot, "vICMS", moeda(vICMS));
        append(icmsTot, "vICMSDeson", moeda(vICMSDeson));
        if (vFcpUfDest.signum() > 0 || vIcmsUfDest.signum() > 0 || vIcmsUfRemet.signum() > 0) {
            append(icmsTot, "vFCPUFDest", moeda(vFcpUfDest));
            append(icmsTot, "vICMSUFDest", moeda(vIcmsUfDest));
            append(icmsTot, "vICMSUFRemet", moeda(vIcmsUfRemet));
        }
        append(icmsTot, "vFCP", moeda(vFCP));
        append(icmsTot, "vBCST", moeda(vBCST));
        append(icmsTot, "vST", moeda(vST));
        append(icmsTot, "vFCPST", moeda(vFCPST));
        append(icmsTot, "vFCPSTRet", moeda(vFCPSTRet));
        BigDecimal qbcMono = decimalOuZero(memoria.get("totalQbcMono"));
        BigDecimal vIcmsMono = decimalOuZero(memoria.get("totalValorIcmsMono"));
        BigDecimal qbcMonoReten = decimalOuZero(memoria.get("totalQbcMonoReten"));
        BigDecimal vIcmsMonoReten = decimalOuZero(memoria.get("totalValorIcmsMonoReten"));
        BigDecimal qbcMonoRet = decimalOuZero(memoria.get("totalQbcMonoRet"));
        BigDecimal vIcmsMonoRet = decimalOuZero(memoria.get("totalValorIcmsMonoRet"));
        if (qbcMono.signum() > 0 || vIcmsMono.signum() > 0 || qbcMonoReten.signum() > 0 || vIcmsMonoReten.signum() > 0
                || qbcMonoRet.signum() > 0 || vIcmsMonoRet.signum() > 0) {
            append(icmsTot, "qBCMono", moeda(qbcMono));
            append(icmsTot, "vICMSMono", moeda(vIcmsMono));
            append(icmsTot, "qBCMonoReten", moeda(qbcMonoReten));
            append(icmsTot, "vICMSMonoReten", moeda(vIcmsMonoReten));
            append(icmsTot, "qBCMonoRet", moeda(qbcMonoRet));
            append(icmsTot, "vICMSMonoRet", moeda(vIcmsMonoRet));
        }
        append(icmsTot, "vProd", moeda(vProd));
        append(icmsTot, "vFrete", moeda(vFrete));
        append(icmsTot, "vSeg", moeda(vSeg));
        append(icmsTot, "vDesc", moeda(vDesc));
        append(icmsTot, "vII", "0.00");
        append(icmsTot, "vIPI", moeda(vIPI));
        append(icmsTot, "vIPIDevol", "0.00");
        append(icmsTot, "vPIS", moeda(vPIS));
        append(icmsTot, "vCOFINS", moeda(vCOFINS));
        append(icmsTot, "vOutro", moeda(vOutro));
        append(icmsTot, "vNF", moeda(vNF));
        append(icmsTot, "vTotTrib", moeda(vTotTrib));

        Element antigoIss = direct(total, "ISSQNtot");
        if (antigoIss != null) total.removeChild(antigoIss);
        boolean temServico = flag(memoria, "temServicoIssqn")
                || (memoria.get("issqnDataCompetencia") != null && !texto(memoria, "issqnDataCompetencia").isBlank());
        if (temServico) {
            Element iss = criarIssqnTot(total.getOwnerDocument(), memoria, vProd);
            Element proximo = direct(total, "retTrib");
            if (proximo != null) total.insertBefore(iss, proximo); else total.appendChild(iss);
        }
        preencherRetencoes(total, memoria);
        Element antigoIbs = direct(total, "IBSCBSTot");
        if (antigoIbs != null) total.removeChild(antigoIbs);
        Element antigoVnfTot = direct(total, "vNFTot");
        if (antigoVnfTot != null) total.removeChild(antigoVnfTot);
        if (temIbsCbs) {
            Element ibs = criarIbsCbsTot(total.getOwnerDocument(), memoria);
            total.appendChild(ibs);
            append(total, "vNFTot", moeda(vNF.add(decimalOuZero(memoria.get("totalValorIbs")))
                    .add(decimalOuZero(memoria.get("totalValorCbs")))));
        }
        return vNF;
    }

    private BigDecimal totalMemoria(Map<String, Object> memoria, String campo, BigDecimal fallback) {
        return memoria.get(campo) == null ? fallback : decimalOuZero(memoria.get(campo));
    }

    private boolean flag(Map<String, Object> t, String campo) {
        Object v = t.get(campo);
        return v instanceof Boolean b ? b : "true".equalsIgnoreCase(String.valueOf(v));
    }

    private Element criarIssqnTot(Document doc, Map<String, Object> memoria, BigDecimal vServFallback) {
        Element iss = doc.createElementNS(NS, "ISSQNtot");
        append(iss, "vServ", moeda(memoria.get("totalServicos") == null
                ? vServFallback : decimalOuZero(memoria.get("totalServicos"))));
        append(iss, "vBC", moeda(decimalOuZero(memoria.get("totalIssBase"))));
        append(iss, "vISS", moeda(decimalOuZero(memoria.get("totalIss"))));
        if (decimalOuZero(memoria.get("totalIssPis")).signum() > 0) append(iss, "vPIS", moeda(decimalOuZero(memoria.get("totalIssPis"))));
        if (decimalOuZero(memoria.get("totalIssCofins")).signum() > 0) append(iss, "vCOFINS", moeda(decimalOuZero(memoria.get("totalIssCofins"))));
        String competencia = texto(memoria, "issqnDataCompetencia");
        exigir(!competencia.isBlank(), "ISSQNtot exige a data de competência (dCompet)");
        append(iss, "dCompet", competencia);
        if (decimalOuZero(memoria.get("totalIssDeducao")).signum() > 0) append(iss, "vDeducao", moeda(decimalOuZero(memoria.get("totalIssDeducao"))));
        if (decimalOuZero(memoria.get("totalIssOutrasRetencoes")).signum() > 0) append(iss, "vOutro", moeda(decimalOuZero(memoria.get("totalIssOutrasRetencoes"))));
        if (decimalOuZero(memoria.get("totalIssDescontoIncond")).signum() > 0) append(iss, "vDescIncond", moeda(decimalOuZero(memoria.get("totalIssDescontoIncond"))));
        if (decimalOuZero(memoria.get("totalIssDescontoCond")).signum() > 0) append(iss, "vDescCond", moeda(decimalOuZero(memoria.get("totalIssDescontoCond"))));
        if (decimalOuZero(memoria.get("totalIssRetido")).signum() > 0) append(iss, "vISSRet", moeda(decimalOuZero(memoria.get("totalIssRetido"))));
        String regime = texto(memoria, "issqnRegimeEspecial");
        if (!regime.isBlank()) append(iss, "cRegTrib", regime);
        return iss;
    }

    private Element criarIbsCbsTot(Document doc, Map<String, Object> memoria) {
        Element ibs = doc.createElementNS(NS, "IBSCBSTot");
        append(ibs, "vBCIBSCBS", moeda(decimalOuZero(memoria.get("totalBaseIbsCbs"))));
        Element gIBS = doc.createElementNS(NS, "gIBS");
        Element ibsUf = doc.createElementNS(NS, "gIBSUF");
        append(ibsUf, "vDif", moeda(decimalOuZero(memoria.get("totalIbsUfDiferimento"))));
        append(ibsUf, "vDevTrib", moeda(decimalOuZero(memoria.get("totalIbsUfDevolucao"))));
        append(ibsUf, "vIBSUF", moeda(decimalOuZero(memoria.get("totalValorIbsUf"))));
        gIBS.appendChild(ibsUf);
        Element ibsMun = doc.createElementNS(NS, "gIBSMun");
        append(ibsMun, "vDif", moeda(decimalOuZero(memoria.get("totalIbsMunDiferimento"))));
        append(ibsMun, "vDevTrib", moeda(decimalOuZero(memoria.get("totalIbsMunDevolucao"))));
        append(ibsMun, "vIBSMun", moeda(decimalOuZero(memoria.get("totalValorIbsMun"))));
        gIBS.appendChild(ibsMun);
        append(gIBS, "vIBS", moeda(decimalOuZero(memoria.get("totalValorIbs"))));
        append(gIBS, "vCredPres", moeda(decimalOuZero(memoria.get("totalCreditoPresumidoIbs"))));
        append(gIBS, "vCredPresCondSus", "0.00");
        ibs.appendChild(gIBS);
        Element gCBS = doc.createElementNS(NS, "gCBS");
        append(gCBS, "vDif", moeda(decimalOuZero(memoria.get("totalCbsDiferimento"))));
        append(gCBS, "vDevTrib", moeda(decimalOuZero(memoria.get("totalCbsDevolucao"))));
        append(gCBS, "vCBS", moeda(decimalOuZero(memoria.get("totalValorCbs"))));
        append(gCBS, "vCredPres", moeda(decimalOuZero(memoria.get("totalCreditoPresumidoCbs"))));
        append(gCBS, "vCredPresCondSus", "0.00");
        ibs.appendChild(gCBS);
        BigDecimal estornoIbs = decimalOuZero(memoria.get("totalEstornoCreditoIbs"));
        BigDecimal estornoCbs = decimalOuZero(memoria.get("totalEstornoCreditoCbs"));
        if (estornoIbs.signum() > 0 || estornoCbs.signum() > 0) {
            Element g = doc.createElementNS(NS, "gEstornoCred");
            append(g, "vIBSEstCred", moeda(estornoIbs));
            append(g, "vCBSEstCred", moeda(estornoCbs));
            ibs.appendChild(g);
        }
        return ibs;
    }

    private void preencherRetencoes(Element total, Map<String, Object> memoria) {
        Map<String, Object> ret = mapOuVazio(memoria.get("tributosRetidos"));
        List<String> tags = List.of("vRetPIS", "vRetCOFINS", "vRetCSLL", "vBCIRRF", "vIRRF", "vBCRetPrev", "vRetPrev");
        List<String> campos = List.of("valorRetPis", "valorRetCofins", "valorRetCsll", "baseIrrf", "valorIrrf", "baseRetPrev", "valorRetPrev");
        Element antigo = direct(total, "retTrib");
        if (antigo != null) total.removeChild(antigo);
        boolean temValor = false;
        for (String campo : campos) if (decimalOuZero(ret.get(campo)).signum() > 0) temValor = true;
        if (!temValor) return;
        Element grupo = total.getOwnerDocument().createElementNS(NS, "retTrib");
        for (int i = 0; i < tags.size(); i++) {
            BigDecimal v = decimalOuZero(ret.get(campos.get(i)));
            if (v.signum() > 0) append(grupo, tags.get(i), moeda(v));
        }
        total.appendChild(grupo);
    }

    private void preencherTransporte(Element inf, Map<String, Object> transporte, Map<String, Object> emitente) {
        Element transp = first(inf, "transp");
        while (transp.hasChildNodes()) transp.removeChild(transp.getFirstChild());
        Document doc = transp.getOwnerDocument();
        String mod = texto(transporte, "modalidadeFrete");
        exigir(mod.matches("[0-4]|9"), "Modalidade do frete inválida: informe 0, 1, 2, 3, 4 ou 9");
        append(transp, "modFrete", mod);
        String nome = texto(transporte, "transportadora");
        String documento = digitos(texto(transporte, "documentoTransportadora"));
        if (!nome.isBlank() || !documento.isBlank()) {
            Element t = doc.createElementNS(NS, "transporta");
            if (!documento.isBlank()) {
                exigir(documento.length() == 11 || documento.length() == 14, "Documento da transportadora deve ser CPF ou CNPJ");
                append(t, documento.length() == 11 ? "CPF" : "CNPJ", documento);
            }
            if (!nome.isBlank()) append(t, "xNome", limitar(nome, 60));
            transp.appendChild(t);
        }
        String placa = texto(transporte, "placaVeiculo").toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
        if (!placa.isBlank()) {
            Element v = doc.createElementNS(NS, "veicTransp");
            append(v, "placa", limitar(placa, 7));
            String uf = texto(transporte, "ufVeiculo").toUpperCase(Locale.ROOT);
            if (!uf.isBlank()) append(v, "UF", uf);
            transp.appendChild(v);
        }
        BigDecimal qVol = decimalOuZero(transporte.get("quantidadeVolumes"));
        String esp = texto(transporte, "especie");
        String marca = texto(transporte, "marca");
        String num = texto(transporte, "numeracao");
        BigDecimal pesoL = decimalOuZero(transporte.get("pesoLiquido"));
        BigDecimal pesoB = decimalOuZero(transporte.get("pesoBruto"));
        if (qVol.signum() > 0 || !esp.isBlank() || !marca.isBlank() || !num.isBlank() || pesoL.signum() > 0 || pesoB.signum() > 0) {
            Element vol = doc.createElementNS(NS, "vol");
            if (qVol.signum() > 0) append(vol, "qVol", qVol.stripTrailingZeros().toPlainString());
            if (!esp.isBlank()) append(vol, "esp", limitar(esp, 60));
            if (!marca.isBlank()) append(vol, "marca", limitar(marca, 60));
            if (!num.isBlank()) append(vol, "nVol", limitar(num, 60));
            if (pesoL.signum() > 0) append(vol, "pesoL", pesoL.setScale(3, RoundingMode.HALF_UP).toPlainString());
            if (pesoB.signum() > 0) append(vol, "pesoB", pesoB.setScale(3, RoundingMode.HALF_UP).toPlainString());
            transp.appendChild(vol);
        }
    }

    private void preencherCobranca(Element inf, Map<String, Object> fiscal) {
        Element antigo = direct(inf, "cobr");
        if (antigo != null) inf.removeChild(antigo);
        List<Map<String, Object>> duplicatas = fiscal.get("duplicatasNfe") instanceof List<?>
                ? maps(fiscal.get("duplicatasNfe"), "duplicatasNfe") : List.of();
        List<Map<String, Object>> validas = new ArrayList<>();
        for (Map<String, Object> d : duplicatas) {
            String numero = texto(d, "numero");
            String vencimento = texto(d, "vencimento");
            BigDecimal valor = decimalOuZero(d.get("valor"));
            if (numero.isBlank() && vencimento.isBlank() && valor.signum() == 0) continue;
            if (numero.isBlank() || vencimento.isBlank() || valor.signum() <= 0)
                throw new IllegalArgumentException("Duplicata incompleta: informe número, vencimento e valor positivo");
            validas.add(d);
        }
        if (validas.isEmpty()) return;
        Document doc = inf.getOwnerDocument();
        Element cobr = doc.createElementNS(NS, "cobr");
        for (Map<String, Object> d : validas) {
            Element dup = doc.createElementNS(NS, "dup");
            append(dup, "nDup", limitar(texto(d, "numero"), 20));
            append(dup, "dVenc", normalizarData(texto(d, "vencimento")));
            append(dup, "vDup", moeda(decimalOuZero(d.get("valor"))));
            cobr.appendChild(dup);
        }
        Element pag = direct(inf, "pag");
        if (pag != null) inf.insertBefore(cobr, pag); else inf.appendChild(cobr);
    }

    private void preencherPagamento(Element inf, Map<String, Object> transporte, BigDecimal valorNota) {
        Element pag = first(inf, "pag");
        while (pag.hasChildNodes()) pag.removeChild(pag.getFirstChild());
        Document doc = pag.getOwnerDocument();
        Element detPag = doc.createElementNS(NS, "detPag");
        String indicador = texto(transporte, "indicadorPagamento");
        if (!indicador.isBlank()) {
            exigir(Set.of("0", "1").contains(indicador), "Indicador de pagamento inválido");
            append(detPag, "indPag", indicador);
        }
        String forma = texto(transporte, "formaPagamento");
        exigir(!forma.isBlank(), "Informe a forma de pagamento da NF-e");
        exigir(CODIGOS_PAGAMENTO.contains(forma), "Código de meio de pagamento inválido: " + forma);
        append(detPag, "tPag", forma);
        String descricao = texto(transporte, "descricaoPagamento");
        if ("99".equals(forma)) {
            exigir(descricao.length() >= 2 && descricao.length() <= 60,
                    "Informe a descrição do meio de pagamento (2 a 60 caracteres) quando usar o código 99 - Outros");
            append(detPag, "xPag", limitar(descricao, 60));
        }
        BigDecimal totalPago = decimalOuZero(transporte.get("totalPago"));
        BigDecimal vPag = totalPago.signum() > 0 ? totalPago.setScale(2, RoundingMode.HALF_UP) : valorNota;
        append(detPag, "vPag", moeda(vPag));
        String dataPagamento = texto(transporte, "dataPagamento");
        if (!dataPagamento.isBlank()) append(detPag, "dPag", normalizarData(dataPagamento));
        String cnpjTransacional = digitos(texto(transporte, "cnpjTransacional"));
        if (!cnpjTransacional.isBlank()) {
            exigir(cnpjTransacional.length() == 14, "CNPJ transacional deve conter 14 dígitos");
            append(detPag, "CNPJPag", cnpjTransacional);
            String uf = texto(transporte, "ufCnpj").toUpperCase(Locale.ROOT);
            if (!uf.isBlank()) append(detPag, "UFPag", uf);
        }
        boolean cartao = "03".equals(forma) || "04".equals(forma);
        boolean eletronico = cartao || Set.of("17", "20", "23", "24").contains(forma);
        String cnpjInstituicao = digitos(texto(transporte, "cnpjInstituicao"));
        String cnpjBeneficiario = digitos(texto(transporte, "cnpjBeneficiario"));
        String idTerminal = texto(transporte, "idTerminal");
        boolean incluirCard = eletronico || !cnpjInstituicao.isBlank() || !cnpjBeneficiario.isBlank() || !idTerminal.isBlank();
        if (incluirCard) {
            Element card = doc.createElementNS(NS, "card");
            append(card, "tpIntegra", valorOu(texto(transporte, "tipoIntegracao"), "2"));
            if (!cnpjInstituicao.isBlank()) {
                exigir(cnpjInstituicao.length() == 14, "CNPJ da instituição de pagamento deve conter 14 dígitos");
                append(card, "CNPJ", cnpjInstituicao);
            }
            if (cartao || eletronico) {
                String bandeira = texto(transporte, "bandeira");
                if (!bandeira.isBlank() && CODIGOS_BANDEIRA_CARTAO.contains(bandeira)) {
                    append(card, "tBand", bandeira);
                }
                String autorizacao = texto(transporte, "numeroAutorizacao");
                if (!autorizacao.isBlank()) append(card, "cAut", limitar(autorizacao, 20));
            }
            if (!cnpjBeneficiario.isBlank()) {
                exigir(cnpjBeneficiario.length() == 14, "CNPJ beneficiário deve conter 14 dígitos");
                append(card, "CNPJReceb", cnpjBeneficiario);
            }
            if (!idTerminal.isBlank()) append(card, "idTermPag", limitar(idTerminal, 40));
            detPag.appendChild(card);
        }
        pag.appendChild(detPag);
        BigDecimal troco = decimalOuZero(transporte.get("troco"));
        if (troco.signum() > 0) append(pag, "vTroco", moeda(troco));
    }

    private void preencherIntermediador(Element inf, Map<String, Object> transporte) {
        if (!"1".equals(texto(transporte, "intermediador"))) return;
        String cnpj = digitos(texto(transporte, "cnpjIntermediador"));
        String id = texto(transporte, "idCadIntTran");
        if (id.isBlank()) id = texto(transporte, "nomeIntermediador");
        exigir(cnpj.length() == 14, "Intermediador: informe o CNPJ com 14 dígitos");
        exigir(!id.isBlank(), "Intermediador: informe o identificador cadastrado no intermediador");
        Document doc = inf.getOwnerDocument();
        Element inter = doc.createElementNS(NS, "infIntermed");
        append(inter, "CNPJ", cnpj);
        append(inter, "idCadIntTran", limitar(id, 60));
        Element pag = direct(inf, "pag");
        if (pag != null && pag.getNextSibling() != null) inf.insertBefore(inter, pag.getNextSibling());
        else inf.appendChild(inter);
    }

    private void preencherComplemento(Element inf, Map<String, Object> complementos, Map<String, Object> transporte) {
        Element info = direct(inf, "infAdic");
        if (info != null) inf.removeChild(info);
        String fisco = texto(complementos, "informacoesFisco");
        String contribuinte = texto(complementos, "informacoesAdicionais");
        String observacoes = texto(transporte, "observacoes");
        if (!observacoes.isBlank()) {
            contribuinte = contribuinte.isBlank() ? "Observações de transporte: " + observacoes
                    : contribuinte + " | Observações de transporte: " + observacoes;
        }
        if (fisco.isBlank() && contribuinte.isBlank()) return;
        Document doc = inf.getOwnerDocument();
        Element novo = doc.createElementNS(NS, "infAdic");
        if (!fisco.isBlank()) append(novo, "infAdFisco", limitar(fisco, 2000));
        if (!contribuinte.isBlank()) append(novo, "infCpl", limitar(contribuinte, 5000));
        inf.appendChild(novo);
    }

    private void preencherAgropecuario(Element inf, Map<String, Object> complementos) {
        List<Map<String, Object>> defensivosInformados = complementos.get("defensivosAgricolas") instanceof List<?>
                ? maps(complementos.get("defensivosAgricolas"), "complementos.defensivosAgricolas") : List.of();
        List<Map<String, Object>> defensivos = new ArrayList<>();
        for (Map<String, Object> d : defensivosInformados) {
            String receita = texto(d, "receita");
            String cpf = digitos(texto(d, "cpfResponsavel"));
            if (receita.isBlank() && cpf.isBlank()) continue;
            exigir(!receita.isBlank() && !cpf.isBlank(),
                    "Defensivo agrícola exige número da receita e CPF do responsável técnico");
            exigir(receita.length() <= 30, "Número da receita do defensivo deve ter até 30 caracteres");
            exigir(cpf.length() == 11, "CPF do responsável técnico do defensivo deve conter 11 dígitos");
            defensivos.add(d);
        }
        exigir(defensivos.size() <= 20, "A NF-e admite no máximo 20 defensivos agrícolas");
        String tipoGuia = texto(complementos, "tipoGuia");
        String ufGuia = texto(complementos, "ufEmissaoGuia").toUpperCase(Locale.ROOT);
        String serieGuia = texto(complementos, "serieGuia");
        String numeroGuia = texto(complementos, "numeroGuia");
        boolean guiaIniciada = !tipoGuia.isBlank() || !ufGuia.isBlank() || !serieGuia.isBlank() || !numeroGuia.isBlank();
        exigir(defensivos.isEmpty() || !guiaIniciada,
                "A NF-e admite defensivos agrícolas OU guia de trânsito no grupo agropecuário, não os dois");
        if (defensivos.isEmpty() && !guiaIniciada) return;
        Document doc = inf.getOwnerDocument();
        Element agro = doc.createElementNS(NS, "agropecuario");
        if (!defensivos.isEmpty()) {
            for (Map<String, Object> d : defensivos) {
                Element def = doc.createElementNS(NS, "defensivo");
                append(def, "nReceituario", texto(d, "receita"));
                append(def, "CPFRespTec", digitos(texto(d, "cpfResponsavel")));
                agro.appendChild(def);
            }
        } else {
            exigir(tipoGuia.matches("[1-7]"), "Tipo da guia de trânsito deve ser 1 a 7");
            codigoUf(ufGuia);
            exigir(numeroGuia.matches("[0-9]{1,9}"), "Número da guia de trânsito deve ter de 1 a 9 dígitos");
            exigir(serieGuia.isBlank() || serieGuia.length() <= 9, "Série da guia de trânsito deve ter até 9 caracteres");
            Element guia = doc.createElementNS(NS, "guiaTransito");
            append(guia, "tpGuia", tipoGuia);
            append(guia, "UFGuia", ufGuia);
            if (!serieGuia.isBlank()) append(guia, "serieGuia", serieGuia);
            append(guia, "nGuia", numeroGuia);
            agro.appendChild(guia);
        }
        inf.appendChild(agro);
    }

    private String normalizarData(String valor) {
        String v = valor == null ? "" : valor.trim();
        if (v.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}.*")) return v.substring(0, 10);
        if (v.matches("[0-9]{2}/[0-9]{2}/[0-9]{4}")) {
            String[] p = v.split("/");
            return p[2] + "-" + p[1] + "-" + p[0];
        }
        throw new IllegalArgumentException("Data inválida para NF-e: " + valor);
    }

    private String aliquota(Object valor) {
        return decimalOuZero(valor).setScale(4, RoundingMode.HALF_UP).toPlainString();
    }

    private String codigoMunicipio(String municipio, String uf) {
        String normal = Normalizer.normalize(municipio == null ? "" : municipio, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").trim().toLowerCase(Locale.ROOT);
        String ufNormalizada = uf == null ? "" : uf.trim().toUpperCase(Locale.ROOT);
        if ("SP".equals(ufNormalizada)) {
            return switch (normal) {
                case "sao paulo" -> "3550308";
                case "barueri" -> "3505708";
                default -> throw new IllegalArgumentException("Município sem código IBGE configurado: " + municipio + "/" + uf);
            };
        }
        throw new IllegalArgumentException("UF sem código de município configurado: " + uf + ". Informe codigoMunicipioIbge no emitente/destinatário.");
    }

    private String montarChave(OffsetDateTime emissao, String cuf, String cnpj, String serie, String numero, String cnf) {
        exigir(cnpj.length() == 14, "CNPJ do emitente deve conter 14 dígitos");
        String base = cuf + emissao.format(DateTimeFormatter.ofPattern("yyMM")) + cnpj + "55"
                + String.format(Locale.ROOT, "%03d", Integer.parseInt(serie))
                + String.format(Locale.ROOT, "%09d", Long.parseLong(numero)) + "1" + cnf;
        int soma = 0, peso = 2;
        for (int i = base.length() - 1; i >= 0; i--) {
            soma += Character.digit(base.charAt(i), 10) * peso;
            peso = peso == 9 ? 2 : peso + 1;
        }
        int resto = soma % 11;
        int dv = resto == 0 || resto == 1 ? 0 : 11 - resto;
        return base + dv;
    }

    private String xml(Document doc) throws Exception {
        TransformerFactory factory = TransformerFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        var transformer = factory.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
        transformer.setOutputProperty(OutputKeys.OMIT_XML_DECLARATION, "no");
        StringWriter out = new StringWriter();
        transformer.transform(new DOMSource(doc), new StreamResult(out));
        return out.toString();
    }

    private Element first(Element parent, String name) {
        Element found = firstOrNull(parent, name);
        if (found == null) throw new IllegalArgumentException("Modelo NF-e sem o grupo " + name);
        return found;
    }
    private Element firstOrNull(Element parent, String name) {
        NodeList list = parent.getElementsByTagNameNS(NS, name);
        return list.getLength() == 0 ? null : (Element) list.item(0);
    }
    private Element direct(Element parent, String name) {
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element e && name.equals(e.getLocalName())) return e;
        return null;
    }
    private List<Element> directs(Element parent, String name) {
        List<Element> found = new ArrayList<>();
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
            if (n instanceof Element e && name.equals(e.getLocalName())) found.add(e);
        return found;
    }
    private void set(Element parent, String name, String value) {
        Element e = direct(parent, name);
        if (e == null) parent.appendChild(element(parent.getOwnerDocument(), name, value)); else e.setTextContent(value);
    }
    private void setDirectIfPresent(Element parent, String name, String value) {
        Element e = direct(parent, name);
        if (value == null && e != null) parent.removeChild(e); else if (value != null) set(parent, name, value);
    }
    private Element element(Document doc, String name, String value) {
        Element e = doc.createElementNS(NS, name); e.setTextContent(value); return e;
    }
    @SuppressWarnings("unchecked") private Map<String, Object> map(Object o, String path) {
        if (!(o instanceof Map<?, ?> m)) throw new IllegalArgumentException("Campo obrigatório ausente ou inválido: " + path);
        return (Map<String, Object>) m;
    }
    @SuppressWarnings("unchecked") private List<Map<String, Object>> maps(Object o, String path) {
        if (!(o instanceof List<?> list)) throw new IllegalArgumentException("Campo obrigatório ausente ou inválido: " + path);
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) result.add(map(item, path + "[]"));
        return result;
    }
    private Map<String, Object> mapOuVazio(Object o) { return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of(); }
    private String texto(Map<String, Object> m, String key) { Object v = m == null ? null : m.get(key); return v == null ? "" : String.valueOf(v).trim(); }
    private String valorOu(String v, String fallback) { return v == null || v.isBlank() ? fallback : v; }
    private String digitos(String v) { return v == null ? "" : v.replaceAll("\\D", ""); }
    private String limitar(String s, int max) { return s == null || s.length() <= max ? (s == null ? "" : s) : s.substring(0, max); }
    private String moeda(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP).toPlainString(); }
    private BigDecimal decimal(Object v, String nome) {
        BigDecimal x = decimalOuZero(v);
        exigir(x.signum() >= 0, nome + " não pode ser negativo");
        if ("quantidade".equals(nome)) exigir(x.signum() > 0, "Quantidade deve ser maior que zero");
        return x;
    }
    private BigDecimal decimalOuZero(Object v) {
        if (v == null || String.valueOf(v).isBlank()) return BigDecimal.ZERO;
        try { return new BigDecimal(String.valueOf(v)).setScale(4, RoundingMode.HALF_UP); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("Valor numérico inválido"); }
    }
    private void exigir(boolean condicao, String mensagem) { if (!condicao) throw new IllegalArgumentException(mensagem); }
}
