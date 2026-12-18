package br.ufpb.iago.backend.repository;

import br.ufpb.iago.backend.model.ProcessedEvent;
import br.ufpb.iago.backend.model.ProcessedEventId;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProcessedEventRepository extends JpaRepository<ProcessedEvent, ProcessedEventId> {
}
