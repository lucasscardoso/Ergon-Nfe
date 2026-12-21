package com.ergon_java_nfe.ergon_java_nfe.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "documentos", schema = "nfe", uniqueConstraints = {
        @UniqueConstraint(name = "uk_documentos_solicitacao", columnNames = "solicitacao_id"),
        @UniqueConstraint(name = "uk_documentos_chave_acesso", columnNames = "chave_acesso")
})
public class Documento {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "solicitacao_id", nullable = false, updatable = false)
    private UUID solicitacaoId;

    @Column(name = "chave_acesso", length = 44)
    private String chaveAcesso;

    private Long numero;
    private Integer serie;

    @Column(name = "modelo", nullable = false, length = 2)
    private String modelo = "55";

    @Enumerated(EnumType.STRING)
    @Column(name = "ambiente", nullable = false, length = 20)
    private AmbienteFiscal ambiente;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    private StatusDocumento status;

    @Column(length = 50)
    private String protocolo;

    @Column(name = "xml_gerado_path", columnDefinition = "TEXT")
    private String xmlGeradoPath;

    @Column(name = "xml_assinado_path", columnDefinition = "TEXT")
    private String xmlAssinadoPath;

    @Column(name = "xml_autorizado_path", columnDefinition = "TEXT")
    private String xmlAutorizadoPath;

    @Column(name = "emitido_em")
    private Instant emitidoEm;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    protected Documento() {}

    public Documento(UUID solicitacaoId, AmbienteFiscal ambiente, StatusDocumento status) {
        this.solicitacaoId = solicitacaoId;
        this.ambiente = ambiente;
        this.status = status;
    }

    @PrePersist
    protected void aoCriar() {
        if (id == null) id = UUID.randomUUID();
        Instant agora = Instant.now();
        criadoEm = agora;
        atualizadoEm = agora;
    }

    @PreUpdate
    protected void aoAtualizar() { atualizadoEm = Instant.now(); }

    public UUID getId() { return id; }
    public UUID getSolicitacaoId() { return solicitacaoId; }
    public String getChaveAcesso() { return chaveAcesso; }
    public void setChaveAcesso(String chaveAcesso) { this.chaveAcesso = chaveAcesso; }
    public Long getNumero() { return numero; }
    public void setNumero(Long numero) { this.numero = numero; }
    public Integer getSerie() { return serie; }
    public void setSerie(Integer serie) { this.serie = serie; }
    public String getModelo() { return modelo; }
    public void setModelo(String modelo) { this.modelo = modelo; }
    public AmbienteFiscal getAmbiente() { return ambiente; }
    public StatusDocumento getStatus() { return status; }
    public void setStatus(StatusDocumento status) { this.status = status; }
    public String getProtocolo() { return protocolo; }
    public void setProtocolo(String protocolo) { this.protocolo = protocolo; }
    public String getXmlGeradoPath() { return xmlGeradoPath; }
    public void setXmlGeradoPath(String xmlGeradoPath) { this.xmlGeradoPath = xmlGeradoPath; }
    public String getXmlAssinadoPath() { return xmlAssinadoPath; }
    public void setXmlAssinadoPath(String xmlAssinadoPath) { this.xmlAssinadoPath = xmlAssinadoPath; }
    public String getXmlAutorizadoPath() { return xmlAutorizadoPath; }
    public void setXmlAutorizadoPath(String xmlAutorizadoPath) { this.xmlAutorizadoPath = xmlAutorizadoPath; }
    public Instant getEmitidoEm() { return emitidoEm; }
    public void setEmitidoEm(Instant emitidoEm) { this.emitidoEm = emitidoEm; }
    public Instant getCriadoEm() { return criadoEm; }
    public Instant getAtualizadoEm() { return atualizadoEm; }
}
