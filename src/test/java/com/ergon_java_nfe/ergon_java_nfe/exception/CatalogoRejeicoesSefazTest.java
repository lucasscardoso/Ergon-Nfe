package com.ergon_java_nfe.ergon_java_nfe.exception;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CatalogoRejeicoesSefazTest {
    @Test
    void catalogoRetornaCodigoNomeEDescricaoParaRetornosObservados() {
        RejeicaoSefazException rejeicao = CatalogoRejeicoesSefaz.criar("441", "xMotivo SEFAZ");

        assertEquals("441", rejeicao.getCodigo());
        assertEquals("DESCRICAO_PAGAMENTO_AUSENTE", rejeicao.getNomeErro());
        assertEquals("Para o meio de pagamento 99 - Outros, a descrição do pagamento é obrigatória no campo xPag.",
                rejeicao.getDescricao());
    }

    @Test
    void codigoDesconhecidoPreservaMotivoSemInventarDescricao() {
        RejeicaoSefazException rejeicao = CatalogoRejeicoesSefaz.criar("600", "Motivo não confirmado");

        assertEquals("600", rejeicao.getCodigo());
        assertEquals("REJEICAO_SEFAZ_NAO_CATALOGADA", rejeicao.getNomeErro());
        assertEquals("Motivo não confirmado", rejeicao.getDescricao());
    }
}
