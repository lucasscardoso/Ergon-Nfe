package com.ergon_java_nfe.ergon_java_nfe.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "eventos", schema = "nfe")
public class Evento {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "solicitacao_id", nullable = false, updatable = false)
    private UUID solicitacaoId;

    @Column(name = "documento_id", updatable = false)
    private UUID documentoId;

    @Column(nullable = false, length = 60, updatable = false)
    private String tipo;

    @Column(length = 30, updatable = false)
    private String codigo;

    @Column(columnDefinition = "TEXT", updatable = false)
    private String descricao;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb", updatable = false)
    private Map<String, Object> dados;

    @Column(name = "ocorrido_em", nullable = false, updatable = false)
    private Instant ocorridoEm;

    protected Evento() {}

    public Evento(UUID solicitacaoId, UUID documentoId, String tipo, String codigo,
                  String descricao, Map<String, Object> dados) {
        this.solicitacaoId = solicitacaoId;
        this.documentoId = documentoId;
        this.tipo = tipo;
        this.codigo = codigo;
        this.descricao = descricao;
        this.dados = dados;
    }

    @PrePersist
    protected void aoCriar() {
        if (id == null) id = UUID.randomUUID();
        if (ocorridoEm == null) ocorridoEm = Instant.now();
    }

    public UUID getId() { return id; }
    public UUID getSolicitacaoId() { return solicitacaoId; }
    public UUID getDocumentoId() { return documentoId; }
    public String getTipo() { return tipo; }
    public String getCodigo() { return codigo; }
    public String getDescricao() { return descricao; }
    public Map<String, Object> getDados() { return dados; }
    public Instant getOcorridoEm() { return ocorridoEm; }
}
