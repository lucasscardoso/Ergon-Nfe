package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe;

import br.com.swconsultoria.nfe.schemas.TEnviNFe;
import br.com.swconsultoria.nfe.util.XmlNfeUtil;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config.JavaNfeProperties;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.mapper.PerfilPainelSimplesHomologacaoMapper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import javax.xml.XMLConstants;
import javax.xml.transform.stream.StreamSource;
import javax.xml.validation.SchemaFactory;
import java.io.StringReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class PerfilPainelSimplesHomologacaoMapperTest {
    @Test
    void xmlGeradoValidaContraXsdOficial() throws Exception {
        Path xsd = Path.of("..", "nfe", "Java_NFe", "schemas", "enviNFe_v4.00.xsd");
        Assumptions.assumeTrue(Files.exists(xsd), "Schemas oficiais disponíveis somente no workspace de desenvolvimento");

        Map<String, Object> envio = payload();
        Map<String, Object> item = primeiroProduto(envio);
        item.put("cstCsosn", "101");
        item.put("baseIcms", 100); item.put("aliquotaIcms", 10); item.put("valorIcms", 10);
        item.put("cstIpi", "50"); item.put("baseIpi", 100); item.put("aliquotaIpi", 10); item.put("valorIpi", 10);
        item.put("cstPis", "01"); item.put("basePis", 100); item.put("aliquotaPis", 1.65); item.put("valorPis", 1.65);
        item.put("cstCofins", "01"); item.put("baseCofins", 100); item.put("aliquotaCofins", 7.6); item.put("valorCofins", 7.60);
        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<verProc>0</verProc>"));
        assertFalse(xml.contains("ERGON-TESTE"));
        SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                .newSchema(xsd.toFile())
                .newValidator()
                .validate(new StreamSource(new StringReader(comAssinaturaEstrutural(xml))));
    }

    /** Insere apenas a estrutura xmldsig exigida pelo XSD; a assinatura real é feita depois do mapper. */
    private String comAssinaturaEstrutural(String xml) {
        String assinatura = "<Signature xmlns=\"http://www.w3.org/2000/09/xmldsig#\"><SignedInfo>"
                + "<CanonicalizationMethod Algorithm=\"http://www.w3.org/TR/2001/REC-xml-c14n-20010315\"/>"
                + "<SignatureMethod Algorithm=\"http://www.w3.org/2000/09/xmldsig#rsa-sha1\"/>"
                + "<Reference URI=\"#NFe00000000000000000000000000000000000000000000\">"
                + "<Transforms><Transform Algorithm=\"http://www.w3.org/2000/09/xmldsig#enveloped-signature\"/>"
                + "<Transform Algorithm=\"http://www.w3.org/TR/2001/REC-xml-c14n-20010315\"/></Transforms>"
                + "<DigestMethod Algorithm=\"http://www.w3.org/2000/09/xmldsig#sha1\"/>"
                + "<DigestValue>AAAA</DigestValue></Reference></SignedInfo>"
                + "<SignatureValue>AAAA</SignatureValue><KeyInfo><X509Data><X509Certificate>AAAA</X509Certificate></X509Data></KeyInfo></Signature>";
        int fechamento = xml.indexOf("</NFe>");
        assertTrue(fechamento > 0);
        return xml.substring(0, fechamento) + assinatura + xml.substring(fechamento);
    }

    @Test
    void todosOsGruposIcmsSuportadosValidamContraXsd() throws Exception {
        Path xsd = Path.of("..", "nfe", "Java_NFe", "schemas", "enviNFe_v4.00.xsd");
        Assumptions.assumeTrue(Files.exists(xsd), "Schemas oficiais disponíveis somente no workspace de desenvolvimento");
        String[][] cenarios = {
                {"1", "102"}, {"1", "201"}, {"1", "202"}, {"1", "203"},
                {"3", "00"}, {"3", "10"}, {"3", "20"}, {"3", "40"}, {"3", "41"}, {"3", "50"}, {"3", "70"}
        };
        for (String[] cenario : cenarios) {
            Map<String, Object> envio = payload();
            emitente(envio).put("crt", cenario[0]);
            Map<String, Object> item = primeiroProduto(envio);
            item.put("cstCsosn", cenario[1]);
            item.put("baseIcms", 100); item.put("aliquotaIcms", 18); item.put("valorIcms", 18);
            if (Set.of("10", "70", "201", "202", "203").contains(cenario[1])) {
                item.put("modalidadeBaseIcmsSt", "4");
                item.put("baseIcmsSt", 200); item.put("aliquotaIcmsSt", 18); item.put("valorIcmsSt", 36);
            }
            if (Set.of("10", "20", "70").contains(cenario[1])) {
                item.put("baseFcp", 100); item.put("aliquotaFcp", 2); item.put("valorFcp", 2);
            }
            if (Set.of("20", "70").contains(cenario[1])) item.put("percentualReducaoIcms", 10);
            String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));
            try {
                SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                        .newSchema(xsd.toFile()).newValidator()
                        .validate(new StreamSource(new StringReader(comAssinaturaEstrutural(xml))));
            } catch (Exception e) {
                throw new AssertionError("CST/CSOSN " + cenario[1] + " gerou XML inválido: " + e.getMessage(), e);
            }
        }
    }

    @Test
    void xmlComTransportePagamentoCompletoIntermediadorEDuplicatasValidaContraXsd() throws Exception {
        Path xsd = Path.of("..", "nfe", "Java_NFe", "schemas", "enviNFe_v4.00.xsd");
        Assumptions.assumeTrue(Files.exists(xsd), "Schemas oficiais disponíveis somente no workspace de desenvolvimento");
        Map<String, Object> envio = payload();
        Map<String, Object> fiscal = map(envio.get("dadosFiscais"));
        Map<String, Object> transporte = transporte(envio);
        transporte.put("formaPagamento", "03");
        transporte.put("bandeira", "01");
        transporte.put("dataPagamento", "2026-12-16");
        transporte.put("cnpjTransacional", "11222333000181");
        transporte.put("ufCnpj", "SP");
        transporte.put("cnpjInstituicao", "11222333000181");
        transporte.put("numeroAutorizacao", "123456");
        transporte.put("cnpjBeneficiario", "44555666000172");
        transporte.put("idTerminal", "TERM-01");
        transporte.put("totalPago", 50);
        transporte.put("troco", 5);
        transporte.put("intermediador", "1");
        transporte.put("cnpjIntermediador", "11222333000181");
        transporte.put("idCadIntTran", "MARKETPLACE-123");
        transporte.put("transportadora", "TRANSPORTADORA TESTE");
        transporte.put("documentoTransportadora", "11222333000181");
        transporte.put("placaVeiculo", "ABC1D23");
        transporte.put("ufVeiculo", "SP");
        transporte.put("quantidadeVolumes", 2);
        transporte.put("especie", "CAIXAS");
        transporte.put("marca", "ERGON");
        transporte.put("numeracao", "1");
        transporte.put("pesoBruto", 10);
        transporte.put("pesoLiquido", 9);
        Map<String, Object> complementos = new HashMap<>();
        complementos.put("informacoesAdicionais", "Informação complementar de teste");
        complementos.put("informacoesFisco", "Informação de interesse do fisco");
        complementos.put("documentosReferenciados", new ArrayList<>(List.of(
                new HashMap<>(Map.of("tipo", "NFe", "chave", "0".repeat(44))))));
        complementos.put("nomeRecebedor", "RECEBEDOR TESTE");
        complementos.put("cnpjRecebedor", "11222333000181");
        complementos.put("logradouroEntrega", "Rua de Entrega");
        complementos.put("numeroEntrega", "10");
        complementos.put("bairroEntrega", "Centro");
        complementos.put("municipioEntrega", "Barueri");
        complementos.put("ufEntrega", "SP");
        complementos.put("cepEntrega", "06409050");
        complementos.put("ibgeMunicipioEntrega", "3505708");
        fiscal.put("complementos", complementos);
        fiscal.put("duplicatasNfe", new ArrayList<>(List.of(
                new HashMap<>(Map.of("numero", "001", "vencimento", "2026-12-20", "valor", 25.0)),
                new HashMap<>(Map.of("numero", "002", "vencimento", "2027-01-20", "valor", 25.0)))));

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<infIntermed><CNPJ>11222333000181</CNPJ><idCadIntTran>MARKETPLACE-123</idCadIntTran></infIntermed>"));
        assertTrue(xml.contains("<cobr><dup><nDup>001</nDup><dVenc>2026-12-20</dVenc><vDup>25.00</vDup></dup>"));
        assertTrue(xml.contains("<NFref><refNFe>" + "0".repeat(44) + "</refNFe></NFref>"));
        assertTrue(xml.contains("<entrega><CNPJ>11222333000181</CNPJ><xNome>RECEBEDOR TESTE</xNome>"));
        SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                .newSchema(xsd.toFile()).newValidator()
                .validate(new StreamSource(new StringReader(comAssinaturaEstrutural(xml))));
    }

    @Test
    void geraEnvelopeDeAcordoComOsDadosFiscaisDoPayload() throws Exception {
        JavaNfeProperties properties = properties("HOMOLOGACAO");
        TEnviNFe envelope = new PerfilPainelSimplesHomologacaoMapper(properties).mapear(payload());
        String xml = XmlNfeUtil.objectToXml(envelope);

        assertEquals(1, envelope.getNFe().size());
        assertTrue(xml.contains("<enviNFe"), "A raiz serializada deve corresponder ao schema do envio");
        assertTrue(xml.contains("<tpAmb>2</tpAmb>"));
        assertTrue(xml.contains("<CRT>1</CRT>"));
        assertTrue(xml.contains("<NCM>85371090</NCM>"));
        assertTrue(xml.contains("<CFOP>5101</CFOP>"));
        assertTrue(xml.contains("<CSOSN>101</CSOSN>"));
        assertTrue(xml.contains("<serie>1</serie>"));
        assertTrue(xml.contains("<nNF>1014</nNF>"));
        assertTrue(xml.matches("(?s).*<dhEmi>2026-12-16T14:00:00-03:00</dhEmi>.*"),
                "dhEmi deve manter data, segundos e fuso horário exigidos pelo XSD: " + xml);
        assertTrue(xml.matches("(?s).*<dhSaiEnt>2026-12-16T14:00:00-03:00</dhSaiEnt>.*"),
                "dhSaiEnt deve manter data, segundos e fuso horário exigidos pelo XSD: " + xml);
        assertTrue(xml.contains("<CST>99</CST>"));
        assertTrue(xml.contains("<tPag>99</tPag>"));
        assertTrue(xml.contains("<xPag>Pagamento de teste</xPag>"));
        assertTrue(xml.contains("3550308"));
        assertTrue(xml.contains("3505708"));
        assertFalse(xml.contains("TESTE DE GERACAO EM HOMOLOGACAO"));
        assertFalse(xml.contains("135265144024277"));
        assertFalse(xml.contains("35261158488593000167550010000010011428490227"));
        assertFalse(xml.contains("<fone></fone>"), "Telefone opcional vazio deve ser omitido do XML");
    }

    @Test
    void usaNcmECfopInformadosIndividualmenteSemValoresFixos() throws Exception {
        Map<String, Object> envio = payload();
        primeiroProduto(envio).put("ncm", "85444200");
        primeiroProduto(envio).put("cfop", "6101");
        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<NCM>85444200</NCM>"));
        assertTrue(xml.contains("<CFOP>6101</CFOP>"));
        assertFalse(xml.contains("<NCM>85371090</NCM>"));
        assertFalse(xml.contains("<CFOP>5101</CFOP>"));
    }

    @Test
    void mapeiaTributacaoIndividualDoItemSemDerivarCsosnDoIndicadorDeIe() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> destinatario = destinatario(envio);
        destinatario.put("inscricaoEstadual", "");
        destinatario.put("indicadorIe", "2");
        Map<String, Object> item = primeiroProduto(envio);
        item.put("cstCsosn", "102");
        item.put("baseIcms", 0); item.put("aliquotaIcms", 0); item.put("valorIcms", 0);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<indIEDest>2</indIEDest>"));
        assertTrue(xml.contains("<ICMSSN102>"));
        assertTrue(xml.contains("<CSOSN>102</CSOSN>"));
        assertFalse(xml.contains("<ICMSSN101>"));
        assertFalse(xml.contains("<pCredSN>"));
    }

    @Test
    void mapeiaIcmsIpiPisECofinsPreenchidosNoItem() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> item = primeiroProduto(envio);
        item.put("cstCsosn", "101");
        item.put("baseIcms", 100); item.put("aliquotaIcms", 10); item.put("valorIcms", 10);
        item.put("cstIpi", "50"); item.put("baseIpi", 100); item.put("aliquotaIpi", 10); item.put("valorIpi", 10);
        item.put("cstPis", "01"); item.put("basePis", 100); item.put("aliquotaPis", 1.65); item.put("valorPis", 1.65);
        item.put("cstCofins", "01"); item.put("baseCofins", 100); item.put("aliquotaCofins", 7.6); item.put("valorCofins", 7.60);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<ICMSSN101>"));
        assertTrue(xml.contains("<pCredSN>10.0000</pCredSN>"));
        assertTrue(xml.contains("<vCredICMSSN>10.00</vCredICMSSN>"));
        assertTrue(xml.contains("<IPITrib>"));
        assertTrue(xml.contains("<CST>50</CST>"));
        assertTrue(xml.contains("<vIPI>10.00</vIPI>"));
        assertTrue(xml.contains("<PISAliq>"));
        assertTrue(xml.contains("<pPIS>1.6500</pPIS>"));
        assertTrue(xml.contains("<vPIS>1.65</vPIS>"));
        assertTrue(xml.contains("<COFINSAliq>"));
        assertTrue(xml.contains("<pCOFINS>7.6000</pCOFINS>"));
        assertTrue(xml.contains("<vCOFINS>7.60</vCOFINS>"));
        assertTrue(xml.contains("<vIPI>10.00</vIPI>"));
    }

    @Test
    void mapeiaRegimeNormalComIcmsProprioETransmiteAmbienteProducaoQuandoHabilitado() throws Exception {
        Map<String, Object> envio = payload();
        emitente(envio).put("crt", "3");
        Map<String, Object> item = primeiroProduto(envio);
        item.put("cstCsosn", "00");
        item.put("modalidadeBaseIcms", "3");
        item.put("baseIcms", 100); item.put("aliquotaIcms", 18); item.put("valorIcms", 18);
        JavaNfeProperties properties = properties("PRODUCAO");
        properties.setProducaoHabilitada(true);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties).mapear(envio));

        assertTrue(xml.contains("<tpAmb>1</tpAmb>"));
        assertTrue(xml.contains("<CRT>3</CRT>"));
        assertTrue(xml.contains("<ICMS00>"));
        assertTrue(xml.contains("<vBC>100.00</vBC>"));
        assertTrue(xml.contains("<pICMS>18.0000</pICMS>"));
        assertTrue(xml.contains("<vICMS>18.00</vICMS>"));
        assertTrue(xml.contains("<vNF>50.00</vNF>"));
    }

    @Test
    void recusaProducaoSemHabilitacaoExplicita() {
        JavaNfeProperties properties = properties("PRODUCAO");
        assertThrows(IllegalStateException.class,
                () -> new PerfilPainelSimplesHomologacaoMapper(properties).mapear(payload()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void rateiaFreteNosItensComSomaIgualAoTotalParaEvitarRejeicao535() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> fiscal = (Map<String, Object>) envio.get("dadosFiscais");
        List<Map<String, Object>> produtos = new ArrayList<>();
        produtos.add(produto("Painel 1", 55962.13));
        produtos.add(produto("Painel 2", 1754.57));
        fiscal.put("produtos", produtos);
        Map<String, Object> memoria = (Map<String, Object>) fiscal.get("memoriaCalculo");
        memoria.put("totalFrete", 500);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        List<BigDecimal> fretesItens = new ArrayList<>();
        Matcher itens = Pattern.compile("(?s)<det\\b.*?</det>").matcher(xml);
        while (itens.find()) {
            Matcher frete = Pattern.compile("<vFrete>([0-9.]+)</vFrete>").matcher(itens.group());
            if (frete.find()) fretesItens.add(new BigDecimal(frete.group(1)));
        }
        assertEquals(2, fretesItens.size(), "Os dois itens devem receber o rateio do frete");
        assertEquals(0, new BigDecimal("484.80").compareTo(fretesItens.get(0)));
        assertEquals(0, new BigDecimal("15.20").compareTo(fretesItens.get(1)));
        assertEquals(0, new BigDecimal("500.00").compareTo(fretesItens.stream().reduce(BigDecimal.ZERO, BigDecimal::add)));
        assertTrue(xml.matches("(?s).*<ICMSTot>.*<vFrete>500\\.00</vFrete>.*</ICMSTot>.*"));
        assertTrue(xml.matches("(?s).*<vUnTrib>[^<]+</vUnTrib><vFrete>484\\.80</vFrete><indTot>1</indTot>.*"));
    }

    @Test
    void serializaTodosOsCodigosVigentesDeMeioDePagamento() throws Exception {
        String[] codigos = {"01", "02", "03", "04", "05", "10", "11", "12", "13", "14", "15",
                "16", "17", "18", "19", "20", "21", "22", "23", "24", "90", "91", "99"};
        PerfilPainelSimplesHomologacaoMapper mapper = new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO"));
        for (String codigo : codigos) {
            String xml = XmlNfeUtil.objectToXml(mapper.mapear(payloadComPagamento(codigo)));
            assertTrue(xml.contains("<tPag>" + codigo + "</tPag>"), "tPag não serializou código " + codigo);
            if ("99".equals(codigo)) assertTrue(xml.contains("<xPag>Pagamento de teste</xPag>"));
            else assertFalse(xml.contains("<xPag>"), "xPag não deve acompanhar tPag " + codigo);
        }
    }

    @Test
    void exigeDescricaoParaOutrosERejeitaCodigoDePagamentoInexistente() {
        PerfilPainelSimplesHomologacaoMapper mapper = new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO"));
        assertThrows(IllegalArgumentException.class, () -> mapper.mapear(payloadComPagamento("99", "")));
        assertThrows(IllegalArgumentException.class, () -> mapper.mapear(payloadComPagamento("06", "")));
    }

    @Test
    void mapeiaCamposDePagamentoTransporteEInformacoesAdicionais() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> transporte = transporte(envio);
        transporte.put("formaPagamento", "03");
        transporte.put("bandeira", "01");
        transporte.put("parcelas", 3);
        transporte.put("cnpjTransacional", "11222333000181");
        transporte.put("ufCnpj", "SP");
        transporte.put("cnpjBeneficiario", "44555666000172");
        transporte.put("idTerminal", "TERM-01");
        transporte.put("dataPagamento", "2026-12-16");
        transporte.put("tipoIntegracao", "2");
        transporte.put("transportadora", "TRANSPORTADORA TESTE");
        transporte.put("documentoTransportadora", "11222333000181");
        transporte.put("placaVeiculo", "ABC1D23");
        transporte.put("ufVeiculo", "SP");
        transporte.put("quantidadeVolumes", 2);
        transporte.put("especie", "CAIXAS");
        transporte.put("marca", "ERGON");
        transporte.put("numeracao", "1");
        transporte.put("pesoBruto", 10);
        transporte.put("pesoLiquido", 9);
        transporte.put("observacoes", "Entregar no período da manhã");
        Map<String, Object> complementos = map(envio.get("dadosFiscais")).get("complementos") instanceof Map<?, ?>
                ? new HashMap<>((Map<String, Object>) map(envio.get("dadosFiscais")).get("complementos")) : new HashMap<>();
        complementos.put("informacoesAdicionais", "Informação complementar de teste");
        map(envio.get("dadosFiscais")).put("complementos", complementos);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<CNPJPag>11222333000181</CNPJPag>"));
        assertTrue(xml.contains("<UFPag>SP</UFPag>"));
        assertTrue(xml.contains("<dPag>2026-12-16</dPag>"));
        assertTrue(xml.contains("<CNPJReceb>44555666000172</CNPJReceb>"));
        assertTrue(xml.contains("<idTermPag>TERM-01</idTermPag>"));
        assertTrue(xml.contains("<tBand>01</tBand>"));
        assertTrue(xml.contains("<xNome>TRANSPORTADORA TESTE</xNome>"));
        assertTrue(xml.contains("<veicTransp><placa>ABC1D23</placa><UF>SP</UF></veicTransp>"));
        assertTrue(xml.contains("<esp>CAIXAS</esp>"));
        assertTrue(xml.contains("<marca>ERGON</marca>"));
        assertTrue(xml.contains("<nVol>1</nVol>"));
        assertTrue(xml.contains("Entregar no período da manhã"));
        assertTrue(xml.contains("Informação complementar de teste"));
    }

    @Test
    void mapeiaVtotTribDoIbptPorItemESomaNoTotal() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> memoria = map(map(envio.get("dadosFiscais")), "memoriaCalculo");
        memoria.put("itens", new ArrayList<>(List.of(new HashMap<>(Map.of("ibptTotalSelecionado", 12.34)))));

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<imposto><vTotTrib>12.34</vTotTrib><ICMS>"));
        assertTrue(xml.matches("(?s).*<ICMSTot>.*<vTotTrib>12\\.34</vTotTrib></ICMSTot>.*"));
        Path xsd = Path.of("..", "nfe", "Java_NFe", "schemas", "enviNFe_v4.00.xsd");
        if (Files.exists(xsd)) {
            SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                    .newSchema(xsd.toFile()).newValidator()
                    .validate(new StreamSource(new StringReader(comAssinaturaEstrutural(xml))));
        }
    }

    @Test
    void mapeiaIpiNaoTributadoEPisCofinsNaoTributados() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> item = primeiroProduto(envio);
        item.put("cstIpi", "53"); item.put("baseIpi", 0); item.put("aliquotaIpi", 0); item.put("valorIpi", 0);
        item.put("cstPis", "07"); item.put("basePis", 0); item.put("aliquotaPis", 0); item.put("valorPis", 0);
        item.put("cstCofins", "07"); item.put("baseCofins", 0); item.put("aliquotaCofins", 0); item.put("valorCofins", 0);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<IPINT><CST>53</CST></IPINT>"));
        assertTrue(xml.contains("<PISNT><CST>07</CST></PISNT>"));
        assertTrue(xml.contains("<COFINSNT><CST>07</CST></COFINSNT>"));
    }

    @Test
    void geraDataHoraSemFracaoDeSegundoQuandoHoraNaoFoiInformada() throws Exception {
        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(payload("")));
        assertTrue(xml.matches("(?s).*<dhEmi>2026-12-16T\\d{2}:\\d{2}:\\d{2}-03:00</dhEmi>.*"));
        assertTrue(xml.matches("(?s).*<dhSaiEnt>2026-12-16T\\d{2}:\\d{2}:\\d{2}-03:00</dhSaiEnt>.*"));
    }

    private JavaNfeProperties properties(String ambiente) {
        JavaNfeProperties properties = new JavaNfeProperties();
        properties.setAmbiente(ambiente);
        properties.setUf("SP");
        return properties;
    }

    private Map<String, Object> produto(String descricao, double valor) {
        Map<String, Object> p = new HashMap<>();
        p.put("tipo", "PRODUTO"); p.put("descricao", descricao); p.put("codigo", ""); p.put("ncm", "85371090");
        p.put("cfop", "5101"); p.put("unidade", "UN"); p.put("quantidade", 1); p.put("valorUnitario", valor);
        p.put("valorTotal", valor); p.put("gtin", "");
        p.put("origemMercadoria", "0"); p.put("cstCsosn", "101"); p.put("modalidadeBaseIcms", "3");
        p.put("baseIcms", 0); p.put("aliquotaIcms", 0); p.put("valorIcms", 0); p.put("percentualReducaoIcms", 0);
        p.put("modalidadeBaseIcmsSt", ""); p.put("baseIcmsSt", 0); p.put("aliquotaIcmsSt", 0); p.put("valorIcmsSt", 0);
        p.put("baseFcp", 0); p.put("aliquotaFcp", 0); p.put("valorFcp", 0);
        p.put("cstIpi", "99"); p.put("enquadramentoIpi", "999"); p.put("baseIpi", 0); p.put("aliquotaIpi", 0); p.put("valorIpi", 0);
        p.put("cstPis", "99"); p.put("basePis", 0); p.put("aliquotaPis", 0); p.put("valorPis", 0);
        p.put("cstCofins", "99"); p.put("baseCofins", 0); p.put("aliquotaCofins", 0); p.put("valorCofins", 0);
        return p;
    }

    private Map<String, Object> payload() { return payload("14:00"); }

    private Map<String, Object> payload(String horaEmissao) {
        Map<String, Object> emitente = mapa(
                "razaoSocial", "ERGON AUTOMATION COMERCIO DE MATERIAIS ELETRICOS E SERVICOS",
                "cnpj", "58488593000167", "inscricaoEstadual", "151935044116", "logradouro", "Rua Saparas",
                "numero", "273", "bairro", "São João Clímaco", "municipio", "São Paulo", "uf", "SP",
                "cep", "04295110", "telefone", "1152148639", "crt", "1");
        Map<String, Object> destinatario = mapa(
                "razaoSocial", "S.F. VIEIRA SERVICOS EMPRESARIAIS LTDA", "cnpjCpf", "25087137000156",
                "inscricaoEstadual", "160511076117", "indicadorIe", "1", "logradouro", "Rua Araras",
                "numero", "78", "bairro", "Jardim California", "municipio", "Barueri", "uf", "SP",
                "cep", "06409050", "pais", "Brasil");
        Map<String, Object> fiscal = new HashMap<>();
        fiscal.put("identificacao", new HashMap<>(Map.of("tipoOperacao", "1", "naturezaOperacao", "Venda",
                "finalidade", "1", "indFinal", "1", "numero", "1014", "serie", "1", "dataEmissao", "2026-12-16",
                "horaEmissao", horaEmissao, "dataSaida", "2026-12-16", "horaSaida", horaEmissao)));
        fiscal.put("emitente", emitente);
        fiscal.put("destinatario", destinatario);
        fiscal.put("produtos", new ArrayList<>(List.of(produto("PAINEL DE TESTE", 50))));
        fiscal.put("transportePagamento", new HashMap<>(Map.of("modalidadeFrete", "9", "formaPagamento", "99",
                "descricaoPagamento", "Pagamento de teste", "indicadorPagamento", "0", "quantidadeVolumes", "1")));
        fiscal.put("memoriaCalculo", new HashMap<>(Map.of("totalFrete", 0)));
        Map<String, Object> envelope = new HashMap<>();
        envelope.put("solicitacaoId", "bf712aa4-137d-4f6d-9a1e-5c3105392b70");
        envelope.put("dadosFiscais", fiscal);
        return envelope;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> map(Object o) { return (Map<String, Object>) o; }
    private Map<String, Object> mapa(Object... pares) {
        Map<String, Object> resultado = new HashMap<>();
        for (int i = 0; i < pares.length; i += 2) resultado.put(String.valueOf(pares[i]), pares[i + 1]);
        return resultado;
    }
    private Map<String, Object> map(Object envelope, String key) { return (Map<String, Object>) map(envelope).get(key); }
    private Map<String, Object> emitente(Map<String, Object> envelope) {
        return (Map<String, Object>) map(map(envelope.get("dadosFiscais")), "emitente");
    }
    private Map<String, Object> destinatario(Map<String, Object> envelope) {
        return (Map<String, Object>) map(map(envelope.get("dadosFiscais")), "destinatario");
    }
    private Map<String, Object> transporte(Map<String, Object> envelope) {
        return (Map<String, Object>) map(map(envelope.get("dadosFiscais")), "transportePagamento");
    }
    @SuppressWarnings("unchecked")
    private Map<String, Object> primeiroProduto(Map<String, Object> envelope) {
        List<Map<String, Object>> produtos = (List<Map<String, Object>>) map(envelope.get("dadosFiscais")).get("produtos");
        return produtos.get(0);
    }
    private Map<String, Object> map(Map<String, Object> m, String key) { return (Map<String, Object>) m.get(key); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payloadComPagamento(String codigo) { return payloadComPagamento(codigo, "Pagamento de teste"); }

    @SuppressWarnings("unchecked")
    private Map<String, Object> payloadComPagamento(String codigo, String descricao) {
        Map<String, Object> result = payload();
        Map<String, Object> transporte = transporte(result);
        transporte.put("formaPagamento", codigo);
        transporte.put("descricaoPagamento", descricao);
        if ("03".equals(codigo) || "04".equals(codigo)) transporte.put("bandeira", "01");
        return result;
    }

    @Test
    void novosGruposIcmsEValidacoesValidaContraXsd() throws Exception {
        String[][] cenarios = {
                {"1", "500"}, {"1", "900"}, {"1", "201"}, {"1", "202"}, {"1", "203"},
                {"3", "51"}, {"3", "60"}, {"3", "41", "st"}, {"3", "60", "st"}, {"3", "61"},
                {"3", "90"}, {"3", "02"}, {"3", "15"}, {"3", "53"}, {"3", "10"}, {"3", "20"}, {"3", "70"}
        };
        for (String[] cenario : cenarios) {
            Map<String, Object> envio = payload();
            emitente(envio).put("crt", cenario[0]);
            Map<String, Object> item = primeiroProduto(envio);
            item.put("cstCsosn", cenario[1]);
            if (cenario.length > 2) item.put("usarIcmsStDestino", true);
            switch (cenario[1]) {
                case "500" -> {
                    item.put("baseIcmsStRetido", 100); item.put("aliquotaIcmsStRetido", 18);
                    item.put("valorIcmsSubstituto", 10); item.put("valorIcmsStRetido", 18);
                    item.put("baseFcpStRetido", 100); item.put("aliquotaFcpStRetido", 2); item.put("valorFcpStRetido", 2);
                    item.put("percentualReducaoBcEfetivo", 10); item.put("baseIcmsEfetivo", 90);
                    item.put("aliquotaIcmsEfetivo", 18); item.put("valorIcmsEfetivo", 16.20);
                }
                case "900" -> {
                    item.put("baseIcms", 100); item.put("aliquotaIcms", 18); item.put("valorIcms", 18);
                    item.put("modalidadeBaseIcmsSt", "4"); item.put("mvaSt", 20); item.put("baseIcmsSt", 200);
                    item.put("aliquotaIcmsSt", 18); item.put("valorIcmsSt", 36);
                    item.put("baseFcpSt", 200); item.put("aliquotaFcpSt", 2); item.put("valorFcpSt", 4);
                    item.put("aliquotaCreditoIcmsSimples", 5); item.put("valorCreditoIcmsSimples", 5);
                }
                case "201" -> {
                    item.put("baseIcms", 100); item.put("aliquotaIcms", 5); item.put("valorIcms", 5);
                    item.put("modalidadeBaseIcmsSt", "4"); item.put("mvaSt", 20); item.put("baseIcmsSt", 200);
                    item.put("aliquotaIcmsSt", 18); item.put("valorIcmsSt", 36);
                    item.put("baseFcpSt", 200); item.put("aliquotaFcpSt", 2); item.put("valorFcpSt", 4);
                }
                case "202", "203" -> {
                    item.put("modalidadeBaseIcmsSt", "4"); item.put("mvaSt", 20); item.put("baseIcmsSt", 200);
                    item.put("aliquotaIcmsSt", 18); item.put("valorIcmsSt", 36);
                    item.put("baseFcpSt", 200); item.put("aliquotaFcpSt", 2); item.put("valorFcpSt", 4);
                }
                case "51" -> {
                    item.put("baseIcms", 100); item.put("aliquotaIcms", 18); item.put("valorIcms", 14.40);
                    item.put("valorIcmsOperacao", 18); item.put("percentualDiferimento", 20); item.put("valorIcmsDiferido", 3.60);
                    item.put("percentualReducaoIcms", 10); item.put("codigoBeneficioFiscalRbc", "SP000001");
                    item.put("baseFcp", 100); item.put("aliquotaFcp", 2); item.put("valorFcp", 2);
                    item.put("percentualFcpDiferimento", 10); item.put("valorFcpDiferido", 0.20); item.put("valorFcpEfetivo", 0.80);
                }
                case "60" -> {
                    item.put("baseIcmsStRetido", 100); item.put("aliquotaIcmsStRetido", 18);
                    item.put("valorIcmsSubstituto", 10); item.put("valorIcmsStRetido", 18);
                    item.put("baseFcpStRetido", 100); item.put("aliquotaFcpStRetido", 2); item.put("valorFcpStRetido", 2);
                    item.put("percentualReducaoBcEfetivo", 10); item.put("baseIcmsEfetivo", 90);
                    item.put("aliquotaIcmsEfetivo", 18); item.put("valorIcmsEfetivo", 16.20);
                    item.put("baseIcmsStDestino", 100); item.put("valorIcmsStDestino", 10);
                }
                case "41" -> {
                    item.put("baseIcmsStRetido", 100); item.put("aliquotaIcmsStRetido", 18); item.put("valorIcmsStRetido", 18);
                    item.put("baseIcmsStDestino", 100); item.put("valorIcmsStDestino", 10);
                }
                case "61" -> {
                    item.put("qbcMonoRet", 1000); item.put("aliquotaAdRemIcmsRet", 0.5); item.put("valorIcmsMonoRet", 500);
                }
                case "90" -> {
                    item.put("baseIcms", 100); item.put("aliquotaIcms", 18); item.put("valorIcms", 18);
                    item.put("percentualReducaoIcms", 10); item.put("modalidadeBaseIcmsSt", "4");
                    item.put("mvaSt", 20); item.put("percentualReducaoBcSt", 10);
                    item.put("baseIcmsSt", 200); item.put("aliquotaIcmsSt", 18); item.put("valorIcmsSt", 36);
                    item.put("baseFcp", 100); item.put("aliquotaFcp", 2); item.put("valorFcp", 2);
                    item.put("baseFcpSt", 200); item.put("aliquotaFcpSt", 2); item.put("valorFcpSt", 4);
                    item.put("valorIcmsDesonerado", 10); item.put("motivoDesoneracaoIcms", "9"); item.put("indicadorDeduzDeson", "0");
                    item.put("valorIcmsStDesonerado", 5); item.put("motivoDesoneracaoIcmsSt", "9");
                }
                case "02" -> {
                    item.put("qbcMono", 1000); item.put("aliquotaAdRemIcms", 0.5); item.put("valorIcmsMono", 500);
                }
                case "15" -> {
                    item.put("qbcMono", 1000); item.put("aliquotaAdRemIcms", 0.5); item.put("valorIcmsMono", 500);
                    item.put("qbcMonoReten", 500); item.put("aliquotaAdRemIcmsReten", 0.7); item.put("valorIcmsMonoReten", 350);
                    item.put("percentualReducaoAdRem", 10); item.put("motivoReducaoAdRem", "9");
                }
                case "53" -> {
                    item.put("qbcMono", 1000); item.put("aliquotaAdRemIcms", 0.5);
                    item.put("valorIcmsMonoOperacao", 500); item.put("percentualDiferimentoMono", 20);
                    item.put("valorIcmsMonoDiferido", 100); item.put("valorIcmsMono", 400);
                    item.put("qbcMonoDif", 200); item.put("aliquotaAdRemIcmsDif", 0.5);
                }
                case "10", "70" -> {
                    if ("70".equals(cenario[1])) item.put("percentualReducaoIcms", 10);
                    item.put("baseIcms", 100); item.put("aliquotaIcms", 18); item.put("valorIcms", 18);
                    item.put("baseFcp", 100); item.put("aliquotaFcp", 2); item.put("valorFcp", 2);
                    item.put("modalidadeBaseIcmsSt", "4"); item.put("mvaSt", 20); item.put("percentualReducaoBcSt", 10);
                    item.put("baseIcmsSt", 200); item.put("aliquotaIcmsSt", 18); item.put("valorIcmsSt", 36);
                    item.put("baseFcpSt", 200); item.put("aliquotaFcpSt", 2); item.put("valorFcpSt", 4);
                    if ("70".equals(cenario[1])) {
                        item.put("valorIcmsDesonerado", 10); item.put("motivoDesoneracaoIcms", "9"); item.put("indicadorDeduzDeson", "0");
                    }
                    item.put("valorIcmsStDesonerado", 5); item.put("motivoDesoneracaoIcmsSt", "9");
                }
                case "20" -> {
                    item.put("baseIcms", 100); item.put("aliquotaIcms", 18); item.put("valorIcms", 18);
                    item.put("percentualReducaoIcms", 10);
                    item.put("baseFcp", 100); item.put("aliquotaFcp", 2); item.put("valorFcp", 2);
                    item.put("valorIcmsDesonerado", 10); item.put("motivoDesoneracaoIcms", "9"); item.put("indicadorDeduzDeson", "0");
                }
                default -> { }
            }
            String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));
            validarXmlXsd(xml, "CST/CSOSN " + cenario[1] + (cenario.length > 2 ? " (ICMSST)" : ""));
        }
    }

    @Test
    void xmlComDifalEPartilhaValidaContraXsd() throws Exception {
        Map<String, Object> envio = payload();
        destinatario(envio).put("uf", "PR"); destinatario(envio).put("municipio", "Curitiba");
        destinatario(envio).put("codigoMunicipioIbge", "4106902");
        Map<String, Object> item = primeiroProduto(envio);
        item.put("baseIcmsUfDest", 1000); item.put("baseFcpUfDest", 100); item.put("aliquotaFcpUfDest", 2);
        item.put("aliquotaIcmsUfDest", 18); item.put("aliquotaIcmsInterestadual", 12);
        item.put("percentualPartilhaIcms", 60); item.put("valorFcpUfDest", 2);
        item.put("valorIcmsUfDest", 36); item.put("valorIcmsUfRemetente", 24);
        Map<String, Object> memoria = map(map(envio.get("dadosFiscais")), "memoriaCalculo");
        memoria.put("totalFcpUfDest", 2); memoria.put("totalIcmsUfDest", 36); memoria.put("totalIcmsUfRemet", 24);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<idDest>2</idDest>"));
        assertTrue(xml.contains("<ICMSUFDest><vBCUFDest>1000.00</vBCUFDest><vBCFCPUFDest>100.00</vBCFCPUFDest>"));
        assertTrue(xml.contains("<pICMSUFDest>18.0000</pICMSUFDest><pICMSInter>12.00</pICMSInter>"));
        assertTrue(xml.contains("<vICMSUFDest>36.00</vICMSUFDest><vICMSUFRemet>24.00</vICMSUFRemet>"));
        assertTrue(xml.contains("<vICMSUFDest>36.00</vICMSUFDest>"));
        validarXmlXsd(xml, "DIFAL e partilha");
    }

    @Test
    void xmlComIbsCbsCbsReduzidoDiferidoDevolvidoEComCreditoPresumidoValidaContraXsd() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> item = primeiroProduto(envio);
        item.put("cstIbsCbs", "000"); item.put("cClassTrib", "000001");
        item.put("baseIbsCbs", 100); item.put("aliquotaIbsUf", 10); item.put("aliquotaIbsMun", 5); item.put("aliquotaCbs", 7);
        item.put("valorIbsUf", 10); item.put("valorIbsMun", 5); item.put("valorIbs", 15); item.put("valorCbs", 7);
        item.put("percentualReducaoIbsUf", 10); item.put("percentualAliquotaEfetivaIbsUf", 9);
        item.put("percentualDiferimentoIbsUf", 10); item.put("valorDiferimentoIbsUf", 1);
        item.put("percentualDevolucaoIbsUf", 5); item.put("valorDevolucaoIbsUf", 0.5);
        item.put("percentualDiferimentoIbsMun", 10); item.put("valorDiferimentoIbsMun", 0.5);
        item.put("percentualDevolucaoIbsMun", 5); item.put("valorDevolucaoIbsMun", 0.25);
        item.put("percentualDiferimentoCbs", 10); item.put("valorDiferimentoCbs", 0.7);
        item.put("percentualDevolucaoCbs", 5); item.put("valorDevolucaoCbs", 0.3);
        item.put("baseCreditoPresumidoIbsCbs", 100); item.put("codigoCreditoPresumido", "01");
        item.put("percentualCreditoPresumidoIbs", 10); item.put("valorCreditoPresumidoIbs", 10);
        item.put("percentualCreditoPresumidoCbs", 20); item.put("valorCreditoPresumidoCbs", 20);
        item.put("valorEstornoCreditoIbs", 1); item.put("valorEstornoCreditoCbs", 2);
        Map<String, Object> memoria = map(map(envio.get("dadosFiscais")), "memoriaCalculo");
        memoria.put("totalBaseIbsCbs", 100); memoria.put("totalValorIbsUf", 10); memoria.put("totalValorIbsMun", 5);
        memoria.put("totalValorIbs", 15); memoria.put("totalValorCbs", 7);
        memoria.put("totalIbsUfDiferimento", 1); memoria.put("totalIbsUfDevolucao", 0.5);
        memoria.put("totalIbsMunDiferimento", 0.5); memoria.put("totalIbsMunDevolucao", 0.25);
        memoria.put("totalCbsDiferimento", 0.7); memoria.put("totalCbsDevolucao", 0.3);
        memoria.put("totalCreditoPresumidoIbs", 10); memoria.put("totalCreditoPresumidoCbs", 20);
        memoria.put("totalEstornoCreditoIbs", 1); memoria.put("totalEstornoCreditoCbs", 2);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<IBSCBS><CST>000</CST><cClassTrib>000001</cClassTrib><gIBSCBS><vBC>100.00</vBC>"));
        assertTrue(xml.contains("<gIBSUF><pIBSUF>10.0000</pIBSUF><gDif><pDif>10.0000</pDif><vDif>1.00</vDif></gDif>"));
        assertTrue(xml.contains("<gDevTrib><pDevTrib>5.0000</pDevTrib><vDevTrib>0.50</vDevTrib></gDevTrib>"));
        assertTrue(xml.contains("<gRed><pRedAliq>10.0000</pRedAliq><pAliqEfet>9.0000</pAliqEfet></gRed><vIBSUF>10.00</vIBSUF>"));
        assertTrue(xml.contains("<vIBS>15.00</vIBS><gCBS><pCBS>7.0000</pCBS>"));
        assertTrue(xml.contains("<gEstornoCred><vIBSEstCred>1.00</vIBSEstCred><vCBSEstCred>2.00</vCBSEstCred></gEstornoCred>"));
        assertTrue(xml.contains("<gCredPresOper><vBCCredPres>100.00</vBCCredPres><cCredPres>01</cCredPres>"));
        assertTrue(xml.contains("<IBSCBSTot><vBCIBSCBS>100.00</vBCIBSCBS><gIBS>"));
        assertTrue(xml.contains("<vNFTot>72.00</vNFTot>"));
        validarXmlXsd(xml, "IBS/CBS normal");
    }

    @Test
    void xmlComIbsCbsTransferenciaEAjusteValidaContraXsd() throws Exception {
        for (String modo : List.of("transferencia", "ajuste")) {
            Map<String, Object> envio = payload();
            Map<String, Object> item = primeiroProduto(envio);
            item.put("cstIbsCbs", "000"); item.put("cClassTrib", "000001");
            if ("transferencia".equals(modo)) {
                item.put("valorTransferenciaCreditoIbs", 10); item.put("valorTransferenciaCreditoCbs", 20);
            } else {
                item.put("competenciaAjusteIbsCbs", "2026-12"); item.put("valorAjusteIbs", 10); item.put("valorAjusteCbs", 20);
            }
            String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));
            assertTrue(xml.contains("transferencia".equals(modo) ? "<gTransfCred><vIBS>10.00</vIBS><vCBS>20.00</vCBS></gTransfCred>"
                    : "<gAjusteCompet><competApur>2026-12</competApur><vIBS>10.00</vIBS><vCBS>20.00</vCBS></gAjusteCompet>"));
            validarXmlXsd(xml, "IBS/CBS " + modo);
        }
    }

    @Test
    void xmlComIssqnDeServicoValidaContraXsdSemEmitirIcms() throws Exception {
        Map<String, Object> envio = payload();
        Map<String, Object> item = primeiroProduto(envio);
        item.put("tipo", "SERVICO"); item.put("ncm", "00"); item.put("descricao", "Serviço de instalação");
        item.put("quantidade", 1); item.put("valorUnitario", 100); item.put("valorTotal", 100);
        item.put("cstPis", "99"); item.put("basePis", 0); item.put("aliquotaPis", 0); item.put("valorPis", 0);
        item.put("cstCofins", "99"); item.put("baseCofins", 0); item.put("aliquotaCofins", 0); item.put("valorCofins", 0);
        Map<String, Object> iss = new HashMap<>();
        iss.put("vBC", 100); iss.put("vAliq", 5); iss.put("vISSQN", 5); iss.put("cMunFG", "3550308");
        iss.put("cListServ", "07.02"); iss.put("indISS", "1"); iss.put("indIncentivo", "2");
        iss.put("vDeducao", 0); iss.put("vOutro", 0); iss.put("vDescIncond", 0); iss.put("vDescCond", 0); iss.put("vISSRet", 0);
        iss.put("cServico", ""); iss.put("cMun", ""); iss.put("cPais", ""); iss.put("nProcesso", "");
        item.put("issqn", iss);
        Map<String, Object> memoria = map(map(envio.get("dadosFiscais")), "memoriaCalculo");
        memoria.put("temServicoIssqn", true); memoria.put("issqnDataCompetencia", "2026-12-16");
        memoria.put("issqnRegimeEspecial", "1"); memoria.put("totalServicos", 100);
        memoria.put("totalIssBase", 100); memoria.put("totalIss", 5); memoria.put("totalIssPis", 0); memoria.put("totalIssCofins", 0);

        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(envio));

        assertTrue(xml.contains("<ISSQN><vBC>100.00</vBC><vAliq>5.0000</vAliq><vISSQN>5.00</vISSQN>"));
        assertTrue(xml.contains("<cListServ>07.02</cListServ>"));
        assertTrue(xml.contains("<ISSQNtot><vServ>100.00</vServ><vBC>100.00</vBC><vISS>5.00</vISS>"));
        assertTrue(xml.contains("<dCompet>2026-12-16</dCompet>"));
        assertTrue(!xml.contains("<ICMS>"));
        validarXmlXsd(xml, "ISSQN de serviço");
    }

    @Test
    void xmlComReferenciaSigilosaDefensivoEGuiaDeTransitoValidaContraXsd() throws Exception {
        Map<String, Object> comDefensivo = payload();
        Map<String, Object> fiscal = map(comDefensivo.get("dadosFiscais"));
        Map<String, Object> complementos = new HashMap<>();
        complementos.put("documentosReferenciados", new ArrayList<>(List.of(
                new HashMap<>(Map.of("tipo", "NFe", "chave", "0".repeat(44), "sigiloFiscal", true)))));
        complementos.put("defensivosAgricolas", new ArrayList<>(List.of(
                new HashMap<>(Map.of("receita", "REC-001", "cpfResponsavel", "52998224725")))));
        fiscal.put("complementos", complementos);
        String xml = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(comDefensivo));
        assertTrue(xml.contains("<refNFeSig>" + "0".repeat(44) + "</refNFeSig>"));
        assertTrue(xml.contains("<agropecuario><defensivo><nReceituario>REC-001</nReceituario><CPFRespTec>52998224725</CPFRespTec></defensivo></agropecuario>"));
        validarXmlXsd(xml, "referência sigilosa e defensivo");

        Map<String, Object> comGuia = payload();
        Map<String, Object> fiscalGuia = map(comGuia.get("dadosFiscais"));
        Map<String, Object> compGuia = new HashMap<>();
        compGuia.put("tipoGuia", "1"); compGuia.put("ufEmissaoGuia", "SP");
        compGuia.put("serieGuia", "A"); compGuia.put("numeroGuia", "12345");
        fiscalGuia.put("complementos", compGuia);
        String xmlGuia = XmlNfeUtil.objectToXml(new PerfilPainelSimplesHomologacaoMapper(properties("HOMOLOGACAO")).mapear(comGuia));
        assertTrue(xmlGuia.contains("<agropecuario><guiaTransito><tpGuia>1</tpGuia><UFGuia>SP</UFGuia><serieGuia>A</serieGuia><nGuia>12345</nGuia></guiaTransito></agropecuario>"));
        validarXmlXsd(xmlGuia, "guia de trânsito");
    }

    private void validarXmlXsd(String xml, String contexto) throws Exception {
        Path xsd = Path.of("..", "nfe", "Java_NFe", "schemas", "enviNFe_v4.00.xsd");
        Assumptions.assumeTrue(Files.exists(xsd), "Schemas oficiais disponíveis somente no workspace de desenvolvimento");
        try {
            SchemaFactory.newInstance(XMLConstants.W3C_XML_SCHEMA_NS_URI)
                    .newSchema(xsd.toFile()).newValidator()
                    .validate(new StreamSource(new StringReader(comAssinaturaEstrutural(xml))));
        } catch (Exception e) {
            throw new AssertionError("XML inválido para " + contexto + ": " + e.getMessage(), e);
        }
    }
}
