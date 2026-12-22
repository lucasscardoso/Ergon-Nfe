package com.ergon_java_nfe.ergon_java_nfe.repository;

import com.ergon_java_nfe.ergon_java_nfe.model.Solicitacao;
import com.ergon_java_nfe.ergon_java_nfe.model.StatusSolicitacao;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.List;
import java.util.UUID;
import java.time.Instant;

public interface SolicitacaoRepository extends JpaRepository<Solicitacao, UUID> {

    Optional<Solicitacao> findByIdempotencyKey(String idempotencyKey);

    @Query(value = """
            select *
              from nfe.solicitacoes
             where status = 'PROCESSANDO'
               and atualizado_em < :limite
             order by atualizado_em
             limit 100
             for update skip locked
            """, nativeQuery = true)
    List<Solicitacao> buscarProcessamentosAbandonadosParaAtualizacao(
            @Param("limite") Instant limite);

    @Query(value = """
            select *
              from nfe.solicitacoes
             where status = 'AGUARDANDO_REPROCESSAMENTO'
               and proxima_retentativa_em is not null
               and proxima_retentativa_em <= :agora
             order by proxima_retentativa_em
             limit 50
            """, nativeQuery = true)
    List<Solicitacao> buscarRetentativasVencidas(@Param("agora") Instant agora);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Solicitacao s where s.id = :id")
    Optional<Solicitacao> findByIdForUpdate(@Param("id") UUID id);

    @Modifying
    @Query(value = """
            insert into nfe.solicitacoes
                (id, correlation_id, idempotency_key, status, payload, tentativas, criado_em, atualizado_em)
            values
                (:id, :correlationId, :idempotencyKey, 'RECEBIDA', cast(:payload as jsonb), 0, current_timestamp, current_timestamp)
            on conflict (idempotency_key) do nothing
            """, nativeQuery = true)
    int inserirSeIdempotencyKeyNova(@Param("id") UUID id,
                                    @Param("correlationId") String correlationId,
                                    @Param("idempotencyKey") String idempotencyKey,
                                    @Param("payload") String payload);
}
