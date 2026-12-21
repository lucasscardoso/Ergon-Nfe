package com.ergon_java_nfe.ergon_java_nfe.repository;

import com.ergon_java_nfe.ergon_java_nfe.model.Documento;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface DocumentoRepository extends JpaRepository<Documento, UUID> {
    Optional<Documento> findBySolicitacaoId(UUID solicitacaoId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Documento d where d.id = :id")
    Optional<Documento> findByIdForUpdate(@Param("id") UUID id);
}
