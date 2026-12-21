package com.ergon_java_nfe.ergon_java_nfe.storage;

public enum TipoXmlFiscal {
    GERADO("gerado.xml"),
    ASSINADO("assinado.xml"),
    AUTORIZADO("autorizado.xml");

    private final String nomeArquivo;

    TipoXmlFiscal(String nomeArquivo) { this.nomeArquivo = nomeArquivo; }

    public String getNomeArquivo() { return nomeArquivo; }
}
