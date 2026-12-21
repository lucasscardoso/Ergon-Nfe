package com.ergon_java_nfe.ergon_java_nfe.repository;

import com.ergon_java_nfe.ergon_java_nfe.model.Evento;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EventoRepository extends JpaRepository<Evento, UUID> {
    List<Evento> findAllBySolicitacaoIdOrderByOcorridoEmAsc(UUID solicitacaoId);
}
