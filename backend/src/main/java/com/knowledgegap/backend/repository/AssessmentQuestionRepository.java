package com.knowledgegap.backend.repository;

import com.knowledgegap.backend.model.AssessmentQuestion;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface AssessmentQuestionRepository extends JpaRepository<AssessmentQuestion, Long> {
    List<AssessmentQuestion> findByActiveTrueOrderByCompetencyAscIdAsc();

    List<AssessmentQuestion> findByActiveTrueAndCompetencyIgnoreCase(String competency);

    List<AssessmentQuestion> findByIdInAndActiveTrue(Collection<Long> ids);

    boolean existsByCompetencyIgnoreCaseAndQuestionTextIgnoreCaseAndActiveTrue(String competency, String questionText);

    long countByActiveTrue();
}
