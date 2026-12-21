package com.ergon_java_nfe.ergon_java_nfe.exception;

/** Diagnóstico estruturado de rejeição fiscal retornada pela SEFAZ. */
public class RejeicaoSefazException extends RuntimeException {
    private final String codigo;
    private final String nomeErro;
    private final String descricao;

    public RejeicaoSefazException(String codigo, String nomeErro, String descricao) {
        super(descricao);
        this.codigo = codigo;
        this.nomeErro = nomeErro;
        this.descricao = descricao;
    }

    public String getCodigo() { return codigo; }
    public String getNomeErro() { return nomeErro; }
    public String getDescricao() { return descricao; }
}
