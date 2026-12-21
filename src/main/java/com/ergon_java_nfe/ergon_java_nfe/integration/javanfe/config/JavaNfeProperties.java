package com.ergon_java_nfe.ergon_java_nfe.integration.javanfe.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Locale;

@ConfigurationProperties(prefix = "ergon.nfe")
public class JavaNfeProperties {

    private String ambiente = "HOMOLOGACAO";
    private String uf;
    private String schemasPath;
    private String certificadoPath;
    private String certificadoSenha;
    private boolean producaoHabilitada;
    private boolean transmissaoHomologacaoHabilitada;

    public String getAmbiente() { return ambiente; }
    public void setAmbiente(String ambiente) { this.ambiente = ambiente; }
    public String getUf() { return uf; }
    public void setUf(String uf) { this.uf = uf; }
    public String getSchemasPath() { return schemasPath; }
    public void setSchemasPath(String schemasPath) { this.schemasPath = schemasPath; }
    public String getCertificadoPath() { return certificadoPath; }
    public void setCertificadoPath(String certificadoPath) { this.certificadoPath = certificadoPath; }
    public String getCertificadoSenha() { return certificadoSenha; }
    public void setCertificadoSenha(String certificadoSenha) { this.certificadoSenha = certificadoSenha; }
    public boolean isProducaoHabilitada() { return producaoHabilitada; }
    public void setProducaoHabilitada(boolean producaoHabilitada) { this.producaoHabilitada = producaoHabilitada; }
    public boolean isTransmissaoHomologacaoHabilitada() { return transmissaoHomologacaoHabilitada; }
    public void setTransmissaoHomologacaoHabilitada(boolean habilitada) { this.transmissaoHomologacaoHabilitada = habilitada; }

    /** A transmissão só é permitida no ambiente configurado e com sua habilitação explícita. */
    public boolean isTransmissaoHabilitada() {
        String ambienteNormalizado = ambiente == null ? "" : ambiente.trim().toUpperCase(Locale.ROOT);
        if ("PRODUCAO".equals(ambienteNormalizado)) return producaoHabilitada;
        if ("HOMOLOGACAO".equals(ambienteNormalizado)) return transmissaoHomologacaoHabilitada;
        return false;
    }
}
