package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.DlqMessage;
import br.ufpb.iago.backend.model.DlqStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DlqMessageRepository extends JpaRepository<DlqMessage, UUID> {
    Page<DlqMessage> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<DlqMessage> findByStatusOrderByCreatedAtDesc(DlqStatus status, Pageable pageable);
}
