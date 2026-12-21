package com.ergon_java_nfe.ergon_java_nfe.exception;

import java.util.Map;

/** Códigos efetivamente vistos nos testes de homologação, sem inferir rejeições não confirmadas. */
public final class CatalogoRejeicoesSefaz {
    private static final Map<String, String[]> REJEICOES = Map.of(
            "232", new String[]{"IE_DESTINATARIO_NAO_INFORMADA", "A SEFAZ rejeitou a nota por falta da inscrição estadual do destinatário ou divergência na indicação de contribuinte de ICMS."},
            "441", new String[]{"DESCRICAO_PAGAMENTO_AUSENTE", "Para o meio de pagamento 99 - Outros, a descrição do pagamento é obrigatória no campo xPag."},
            "535", new String[]{"TOTAL_FRETE_DIVERGENTE", "O total de frete informado na NF-e difere da soma dos valores de frete dos itens."}
    );

    private CatalogoRejeicoesSefaz() {}

    public static RejeicaoSefazException criar(String codigo, String motivoSefaz) {
        String codigoSeguro = codigo == null || codigo.isBlank() ? "SEFAZ_SEM_CODIGO" : codigo;
        String[] dados = REJEICOES.get(codigoSeguro);
        if (dados == null) {
            return new RejeicaoSefazException(codigoSeguro, "REJEICAO_SEFAZ_NAO_CATALOGADA",
                    motivoSefaz == null || motivoSefaz.isBlank()
                            ? "A SEFAZ rejeitou a NF-e e não há descrição catalogada para este código."
                            : motivoSefaz);
        }
        return new RejeicaoSefazException(codigoSeguro, dados[0], dados[1]);
    }
}
