package com.knowledgegap.backend.model;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * One multiple-choice question in the central question bank. Questions belong to a competency (subject),
 * not to a department: any department whose role benchmark names that competency is assessed with them.
 */
@Entity
@Table(name = "assessment_questions", indexes = @Index(name = "idx_assessment_questions_competency", columnList = "competency"))
@Getter
@Setter
@NoArgsConstructor
public class AssessmentQuestion {
    public static final int OPTION_COUNT = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Competency name, matched case-insensitively with RoleRequirement.competency. */
    @Column(nullable = false)
    private String competency;

    @Column(nullable = false, length = 1000)
    private String questionText;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "assessment_question_options", joinColumns = @JoinColumn(name = "question_id"))
    @OrderColumn(name = "option_order")
    @Column(name = "option_text", nullable = false, length = 400)
    private List<String> options = new ArrayList<>();

    /** Zero-based index into {@link #options}. */
    @Column(nullable = false)
    private int correctIndex;

    @Column(nullable = false)
    private boolean active = true;

    @Column(nullable = false)
    private Instant createdAt = Instant.now();

    private String createdBy;
}
