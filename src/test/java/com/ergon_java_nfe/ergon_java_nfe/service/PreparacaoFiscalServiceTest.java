package com.ergon_java_nfe.ergon_java_nfe.service;

import br.com.swconsultoria.nfe.dom.ConfiguracoesNfe;
import br.com.swconsultoria.nfe.schemas.TEnviNFe;
import com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.service.JavaNfeGateway;
import com.ergon_java_nfe.ergon_java_nfe.model.AmbienteFiscal;
import com.ergon_java_nfe.ergon_java_nfe.model.Documento;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusDocumento;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import com.ergon_java_nfe.ergon_java_nfe.storage.TipoXmlFiscal;
import com.ergon_java_nfe.ergon_java_nfe.storage.XmlFiscalStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PreparacaoFiscalServiceTest {

    @Mock PersistenciaNfeService persistencia;
    @Mock JavaNfeGateway javaNfe;
    @Mock XmlFiscalStorage storage;
    @Mock ConfiguracoesNfe configuracoes;
    @Mock TEnviNFe envelope;
    @InjectMocks PreparacaoFiscalService service;

    @Test
    void preparaValidaEAssinaSemTransmitir() throws Exception {
        UUID solicitacaoId = UUID.randomUUID();
        Documento documento = mock(Documento.class);
        UUID documentoId = UUID.randomUUID();
        when(documento.getId()).thenReturn(documentoId);
        when(persistencia.tentarIniciarProcessamento(solicitacaoId, AmbienteFiscal.HOMOLOGACAO))
                .thenReturn(new DocumentoEmProcessamento(documento, true));
        when(javaNfe.gerarXml(envelope)).thenReturn("<xml-gerado/>");
        when(javaNfe.assinarXml(configuracoes, "<xml-gerado/>")).thenReturn("<xml-assinado/>");
        when(javaNfe.validarXml(configuracoes, "<xml-assinado/>")).thenReturn(true);
        when(storage.armazenar(eq(AmbienteFiscal.HOMOLOGACAO), any(), eq(documentoId),
                eq(TipoXmlFiscal.GERADO), eq("<xml-gerado/>"))).thenReturn("nfe/HOMOLOGACAO/2026/12/x/gerado.xml");
        when(storage.armazenar(eq(AmbienteFiscal.HOMOLOGACAO), any(), eq(documentoId),
                eq(TipoXmlFiscal.ASSINADO), eq("<xml-assinado/>"))).thenReturn("nfe/HOMOLOGACAO/2026/12/x/assinado.xml");

        Optional<XmlFiscalAssinado> resultado = service.preparar(solicitacaoId,
                AmbienteFiscal.HOMOLOGACAO, configuracoes, envelope);

        assertTrue(resultado.isPresent());
        assertEquals(documentoId, resultado.orElseThrow().documentoId());
        assertEquals("<xml-gerado/>", resultado.orElseThrow().xmlGerado());
        assertEquals("<xml-assinado/>", resultado.orElseThrow().xmlAssinado());
        InOrder ordem = inOrder(javaNfe, storage, persistencia);
        ordem.verify(javaNfe).gerarXml(envelope);
        ordem.verify(persistencia).registrarEvento(eq(solicitacaoId), eq(documentoId),
                eq("DOCUMENTO_GERADO"), isNull(), anyString(), isNull());
        ordem.verify(javaNfe).assinarXml(configuracoes, "<xml-gerado/>");
        ordem.verify(javaNfe).validarXml(configuracoes, "<xml-assinado/>");
        ordem.verify(storage).armazenar(eq(AmbienteFiscal.HOMOLOGACAO), any(), eq(documentoId),
                eq(TipoXmlFiscal.GERADO), eq("<xml-gerado/>"));
        ordem.verify(storage).armazenar(eq(AmbienteFiscal.HOMOLOGACAO), any(), eq(documentoId),
                eq(TipoXmlFiscal.ASSINADO), eq("<xml-assinado/>"));
        ordem.verify(persistencia).registrarCaminhosXml(documentoId,
                "nfe/HOMOLOGACAO/2026/12/x/gerado.xml", "nfe/HOMOLOGACAO/2026/12/x/assinado.xml");
        ordem.verify(persistencia).atualizarStatusDocumento(documentoId, StatusDocumento.ASSINADO);
        verifyNoMoreInteractions(javaNfe);
    }

    @Test
    void rejeicaoDeSchemaMarcaSolicitacaoComFalhaENaoAssina() throws Exception {
        UUID solicitacaoId = UUID.randomUUID();
        UUID documentoId = UUID.randomUUID();
        Documento documento = mock(Documento.class);
        when(documento.getId()).thenReturn(documentoId);
        when(persistencia.tentarIniciarProcessamento(solicitacaoId, AmbienteFiscal.HOMOLOGACAO))
                .thenReturn(new DocumentoEmProcessamento(documento, true));
        when(javaNfe.gerarXml(envelope)).thenReturn("<xml-invalido/>");
        when(javaNfe.assinarXml(configuracoes, "<xml-invalido/>")).thenReturn("<xml-assinado-invalido/>");
        when(javaNfe.validarXml(configuracoes, "<xml-assinado-invalido/>")).thenReturn(false);

        assertThrows(com.ergon_java_nfe.ergon_java_nfe.exception.PreparacaoFiscalException.class,
                () -> service.preparar(solicitacaoId, AmbienteFiscal.HOMOLOGACAO,
                        configuracoes, envelope));

        verify(javaNfe).assinarXml(configuracoes, "<xml-invalido/>");
        verifyNoInteractions(storage);
        verify(persistencia).atualizarStatus(solicitacaoId, StatusSolicitacao.FALHA,
                "Preparação fiscal reprovada");
        verify(persistencia).registrarEvento(eq(solicitacaoId), eq(documentoId),
                eq("ERRO_PROCESSAMENTO"), isNull(), eq("Preparação fiscal reprovada"), anyMap());
    }

    @Test
    void solicitacaoJaReivindicadaNaoExecutaEtapasNovamente() {
        UUID solicitacaoId = UUID.randomUUID();
        when(persistencia.tentarIniciarProcessamento(solicitacaoId, AmbienteFiscal.HOMOLOGACAO))
                .thenReturn(new DocumentoEmProcessamento(null, false));

        Optional<XmlFiscalAssinado> resultado = service.preparar(solicitacaoId,
                AmbienteFiscal.HOMOLOGACAO, configuracoes, envelope);

        assertTrue(resultado.isEmpty());
        verifyNoInteractions(javaNfe);
    }
}
