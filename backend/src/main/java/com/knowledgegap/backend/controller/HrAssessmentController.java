package com.knowledgegap.backend.controller;

import com.knowledgegap.backend.model.AssessmentQuestion;
import com.knowledgegap.backend.model.Department;
import com.knowledgegap.backend.model.RoleRequirement;
import com.knowledgegap.backend.model.User;
import com.knowledgegap.backend.repository.AssessmentQuestionRepository;
import com.knowledgegap.backend.repository.DepartmentRepository;
import com.knowledgegap.backend.repository.RoleRequirementRepository;
import com.knowledgegap.backend.repository.UserRepository;
import com.knowledgegap.backend.security.JwtTokenProvider;
import com.knowledgegap.backend.service.AssessmentCatalogService;
import com.knowledgegap.backend.service.AssessmentPdfParser;
import com.knowledgegap.backend.service.StarterAssessmentPack;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.Instant;
import java.util.*;

/**
 * HR-side management of the central assessment system: the question bank, subjects and a coverage overview that
 * shows which department benchmarks can actually be assessed. Only HR defines benchmarks; employees see whatever
 * the benchmarks of their department resolve to.
 */
@RestController
@RequestMapping("/api/hr/assessment")
public class HrAssessmentController {
    private final AssessmentQuestionRepository questions;
    private final AssessmentCatalogService catalog;
    private final StarterAssessmentPack starterPack;
    private final UserRepository users;
    private final JwtTokenProvider tokens;
    private final DepartmentRepository departments;
    private final RoleRequirementRepository requirements;
    private final AssessmentPdfParser pdfParser;

    public HrAssessmentController(AssessmentQuestionRepository questions, AssessmentCatalogService catalog,
            StarterAssessmentPack starterPack, UserRepository users, JwtTokenProvider tokens,
            DepartmentRepository departments, RoleRequirementRepository requirements, AssessmentPdfParser pdfParser) {
        this.questions = questions;
        this.catalog = catalog;
        this.starterPack = starterPack;
        this.users = users;
        this.tokens = tokens;
        this.departments = departments;
        this.requirements = requirements;
        this.pdfParser = pdfParser;
    }

    @GetMapping("/overview")
    public ResponseEntity<?> overview(@RequestHeader(value = "Authorization", required = false) String auth) {
        if (hr(auth).isEmpty()) return unauthorized();
        return ResponseEntity.ok(catalog.overview());
    }

    /** Questions including correct answers - HR only. Optional ?competency= filter. */
    @GetMapping("/questions")
    @Transactional(readOnly = true)
    public ResponseEntity<?> list(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestParam(required = false) String competency) {
        if (hr(auth).isEmpty()) return unauthorized();
        List<AssessmentQuestion> rows = blank(competency)
                ? questions.findByActiveTrueOrderByCompetencyAscIdAsc()
                : questions.findByActiveTrueAndCompetencyIgnoreCase(competency.trim());
        return ResponseEntity.ok(rows.stream().map(this::view).toList());
    }

    @PostMapping("/questions")
    @Transactional
    public ResponseEntity<?> create(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody Map<String, Object> input) {
        Optional<User> hr = hr(auth);
        if (hr.isEmpty()) return unauthorized();
        Parsed parsed = parse(input);
        Optional<String> problem = catalog.validateQuestion(parsed.competency, parsed.text, parsed.options, parsed.correctIndex);
        if (problem.isPresent()) return bad(problem.get());
        if (questions.existsByCompetencyIgnoreCaseAndQuestionTextIgnoreCaseAndActiveTrue(parsed.competency, parsed.text)) {
            return bad("This question already exists for " + parsed.competency + ".");
        }
        String name = catalog.ensureCompetency(parsed.competency, parsed.category).getName();
        AssessmentQuestion question = new AssessmentQuestion();
        apply(question, name, parsed);
        question.setCreatedAt(Instant.now());
        question.setCreatedBy(hr.get().getEmail());
        return ResponseEntity.status(HttpStatus.CREATED).body(view(questions.save(question)));
    }

    @PostMapping(value = "/questions/parse-pdf", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> parsePdf(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestPart("pdf") MultipartFile pdf) {
        if (hr(auth).isEmpty()) return unauthorized();
        if (pdf == null || pdf.isEmpty()) return bad("Choose a non-empty PDF question paper.");
        if (pdf.getSize() > 10 * 1024 * 1024) {
            return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE)
                    .body(Map.of("message", "PDF files must be 10 MB or smaller."));
        }
        String fileName = pdf.getOriginalFilename() == null ? "" : pdf.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!"application/pdf".equalsIgnoreCase(pdf.getContentType()) && !fileName.endsWith(".pdf")) {
            return bad("Only PDF question papers are allowed.");
        }
        try {
            AssessmentPdfParser.ParseResult result = pdfParser.parse(pdf.getBytes());
            if (result.questions().isEmpty()) {
                return bad("No complete four-option MCQs with answers were detected. Check the paper format and answer key.");
            }
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException exception) {
            return bad(exception.getMessage());
        } catch (IOException exception) {
            return bad("The PDF could not be read.");
        }
    }

    @PostMapping("/questions/import")
    @Transactional
    public ResponseEntity<?> importQuestions(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody(required = false) ImportQuestionsRequest input) {
        Optional<User> hr = hr(auth);
        if (hr.isEmpty()) return unauthorized();
        if (input == null || blank(input.department()) || blank(input.competency())) {
            return bad("Choose a department and subject.");
        }
        if (input.questions() == null || input.questions().isEmpty() || input.questions().size() > 200) {
            return bad("Review between 1 and 200 questions before saving.");
        }
        Optional<Department> department = departments.findByNameIgnoreCase(input.department().trim());
        if (department.isEmpty()) return bad("Choose a department created by HR.");
        String departmentName = department.get().getName();
        String competency = input.competency().trim();
        boolean benchmarked = requirements.findAllByOrderByRoleNameAsc().stream().anyMatch(requirement ->
                requirement.getRoleName().trim().equalsIgnoreCase(departmentName)
                        && requirement.getCompetency().trim().equalsIgnoreCase(competency));
        if (!benchmarked) return bad("Create a department benchmark for this subject before importing its questions.");

        Set<String> seen = new HashSet<>();
        for (ImportQuestion question : input.questions()) {
            if (question == null) return bad("Every imported question must be complete.");
            Optional<String> problem = catalog.validateQuestion(
                    competency, question.questionText(), question.options(), question.correctIndex());
            if (problem.isPresent()) return bad(problem.get());
            String key = question.questionText().trim().toLowerCase(Locale.ROOT);
            if (!seen.add(key) || questions.existsByCompetencyIgnoreCaseAndQuestionTextIgnoreCaseAndActiveTrue(competency, question.questionText())) {
                return bad("A question in the review is already in the question bank. Remove duplicate questions before saving.");
            }
        }

        String subject = catalog.ensureCompetency(competency, input.category()).getName();
        List<AssessmentQuestion> imported = input.questions().stream().map(question -> {
            AssessmentQuestion item = new AssessmentQuestion();
            item.setCompetency(subject);
            item.setQuestionText(question.questionText().trim());
            item.setOptions(question.options().stream().map(String::trim).toList());
            item.setCorrectIndex(question.correctIndex());
            item.setCreatedAt(Instant.now());
            item.setCreatedBy(hr.get().getEmail());
            return item;
        }).toList();
        questions.saveAll(imported);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "saved", imported.size(), "department", departmentName, "subject", subject));
    }

    @PutMapping("/questions/{id}")
    @Transactional
    public ResponseEntity<?> update(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable Long id, @RequestBody Map<String, Object> input) {
        if (hr(auth).isEmpty()) return unauthorized();
        Optional<AssessmentQuestion> optional = questions.findById(id).filter(AssessmentQuestion::isActive);
        if (optional.isEmpty()) return ResponseEntity.notFound().build();
        Parsed parsed = parse(input);
        Optional<String> problem = catalog.validateQuestion(parsed.competency, parsed.text, parsed.options, parsed.correctIndex);
        if (problem.isPresent()) return bad(problem.get());
        String name = catalog.ensureCompetency(parsed.competency, parsed.category).getName();
        AssessmentQuestion question = optional.get();
        apply(question, name, parsed);
        return ResponseEntity.ok(view(questions.save(question)));
    }

    @DeleteMapping("/questions/{id}")
    @Transactional
    public ResponseEntity<?> delete(@RequestHeader(value = "Authorization", required = false) String auth,
            @PathVariable Long id) {
        if (hr(auth).isEmpty()) return unauthorized();
        if (!questions.existsById(id)) return ResponseEntity.notFound().build();
        questions.deleteById(id);
        return ResponseEntity.noContent().build();
    }

    /** Loads the five-department starter content. Additive and safe to run more than once. */
    @PostMapping("/starter-pack")
    @Transactional
    public ResponseEntity<?> loadStarterPack(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody(required = false) Map<String, Object> input) {
        Optional<User> hr = hr(auth);
        if (hr.isEmpty()) return unauthorized();
        boolean includeBenchmarks = input == null || !Boolean.FALSE.equals(input.get("includeBenchmarks"));
        Map<String, Integer> added = starterPack.apply(includeBenchmarks, hr.get().getEmail());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("added", added);
        body.put("overview", catalog.overview());
        return ResponseEntity.ok(body);
    }

    // ---------------------------------------------------------------- helpers

    private record Parsed(String competency, String category, String text, List<String> options, Integer correctIndex) {}
    public record ImportQuestion(String questionText, List<String> options, Integer correctIndex) {}
    public record ImportQuestionsRequest(
            String department, String competency, String category, List<ImportQuestion> questions) {}

    private Parsed parse(Map<String, Object> input) {
        List<String> options = null;
        if (input.get("options") instanceof List<?> raw) {
            options = raw.stream().map(item -> item == null ? "" : item.toString().trim()).toList();
        }
        Integer correct = input.get("correctIndex") instanceof Number number ? number.intValue() : null;
        return new Parsed(text(input.get("competency")), text(input.get("category")), text(input.get("questionText")), options, correct);
    }

    private void apply(AssessmentQuestion question, String competencyName, Parsed parsed) {
        question.setCompetency(competencyName);
        question.setQuestionText(parsed.text);
        question.setOptions(new ArrayList<>(parsed.options));
        question.setCorrectIndex(parsed.correctIndex);
    }

    private Map<String, Object> view(AssessmentQuestion question) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", question.getId());
        row.put("competency", question.getCompetency());
        row.put("questionText", question.getQuestionText());
        row.put("options", new ArrayList<>(question.getOptions()));
        row.put("correctIndex", question.getCorrectIndex());
        row.put("createdBy", question.getCreatedBy());
        row.put("createdAt", question.getCreatedAt());
        return row;
    }

    private Optional<User> hr(String auth) {
        if (auth == null || !auth.startsWith("Bearer ")) return Optional.empty();
        String token = auth.substring(7);
        if (!tokens.validateToken(token)) return Optional.empty();
        try {
            return users.findByEmail(tokens.getEmailFromJWT(token))
                    .filter(user -> user.getStatus() == null || "APPROVED".equalsIgnoreCase(user.getStatus()))
                    .filter(user -> "ROLE_HR".equals(user.getRole()) || "ROLE_ADMIN".equals(user.getRole()));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

    private ResponseEntity<?> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "A valid HR session is required."));
    }

    private ResponseEntity<?> bad(String message) {
        return ResponseEntity.badRequest().body(Map.of("message", message));
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
