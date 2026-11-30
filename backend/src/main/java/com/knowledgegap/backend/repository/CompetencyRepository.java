package com.knowledgegap.backend.repository;

import com.knowledgegap.backend.model.Competency;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface CompetencyRepository extends JpaRepository<Competency, Long> {
    List<Competency> findByActiveTrueOrderByNameAsc();

    Optional<Competency> findByNameIgnoreCase(String name);
}
