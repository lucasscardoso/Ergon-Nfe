package com.ergon_java_nfe.ergon_java_nfe.model;


import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "solicitacoes", schema = "nfe")
public class Solicitacao {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "correlation_id", nullable = false, length = 100)
    private String correlationId;

    @Column(name = "idempotency_key", nullable = false, length = 150)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 40)
    private StatusSolicitacao status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Column(name = "tentativas", nullable = false)
    private Integer tentativas = 0;

    @Column(name = "erro", columnDefinition = "TEXT")
    private String erro;

    @Column(length = 30)
    private String recibo;

    @Column(name = "chave_acesso", length = 44, columnDefinition = "char(44)")
    private String chaveAcesso;

    @Column(name = "proxima_retentativa_em")
    private Instant proximaRetentativaEm;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private Instant criadoEm;

    @Column(name = "atualizado_em", nullable = false)
    private Instant atualizadoEm;

    @PrePersist
    protected void aoCriar() {
        Instant agora = Instant.now();

        if (id == null) {
            id = UUID.randomUUID();
        }

        if (tentativas == null) {
            tentativas = 0;
        }

        criadoEm = agora;
        atualizadoEm = agora;
    }

    @PreUpdate
    protected void aoAtualizar() {
        atualizadoEm = Instant.now();
    }

    // Getters e setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public String getCorrelationId() {
        return correlationId;
    }

    public void setCorrelationId(String correlationId) {
        this.correlationId = correlationId;
    }

    public String getIdempotencyKey() {
        return idempotencyKey;
    }

    public void setIdempotencyKey(String idempotencyKey) {
        this.idempotencyKey = idempotencyKey;
    }

    public StatusSolicitacao getStatus() {
        return status;
    }

    public void setStatus(StatusSolicitacao status) {
        this.status = status;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public void setPayload(Map<String, Object> payload) {
        this.payload = payload;
    }

    public Integer getTentativas() {
        return tentativas;
    }

    public void setTentativas(Integer tentativas) {
        this.tentativas = tentativas;
    }

    public String getErro() {
        return erro;
    }

    public void setErro(String erro) {
        this.erro = erro;
    }

    public String getRecibo() {
        return recibo;
    }

    public String getChaveAcesso() {
        return chaveAcesso;
    }

    public Instant getProximaRetentativaEm() {
        return proximaRetentativaEm;
    }

    public Instant getCriadoEm() {
        return criadoEm;
    }

    public Instant getAtualizadoEm() {
        return atualizadoEm;
    }

    public void registrarTentativa(StatusSolicitacao novoStatus, String erro) {
        this.status = novoStatus;
        this.erro = erro;
        this.tentativas = this.tentativas + 1;
    }

    public void atualizarStatus(StatusSolicitacao novoStatus, String erro) {
        this.status = novoStatus;
        this.erro = erro;
    }

    /** Guarda o lote recebido sem protocolo para retomada periódica pela consulta do recibo. */
    public void registrarLotePendente(String recibo, String chaveAcesso, String erro) {
        this.status = StatusSolicitacao.PROCESSANDO;
        this.recibo = recibo;
        this.chaveAcesso = chaveAcesso;
        this.erro = erro;
    }

    /** Agenda a próxima consulta e contabiliza a tentativa de retomada. */
    public void agendarRetentativa(Instant proximaRetentativaEm) {
        this.proximaRetentativaEm = proximaRetentativaEm;
        this.tentativas = (this.tentativas == null ? 0 : this.tentativas) + 1;
    }

    /** Define a primeira retentativa sem contabilizar uma tentativa de SEFAZ. */
    public void definirProximaRetentativa(Instant proximaRetentativaEm) {
        this.proximaRetentativaEm = proximaRetentativaEm;
    }

    public void limparAgendamentoRetentativa() {
        this.proximaRetentativaEm = null;
    }
}
