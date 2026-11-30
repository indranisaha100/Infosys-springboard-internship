package com.knowledgegap.backend.service;

import com.knowledgegap.backend.model.AssessmentQuestion;
import com.knowledgegap.backend.model.AssessmentScore;
import com.knowledgegap.backend.model.Competency;
import com.knowledgegap.backend.model.RoleRequirement;
import com.knowledgegap.backend.model.User;
import com.knowledgegap.backend.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Central assessment rules. HR defines departments, competencies (subjects), department benchmarks and the question bank;
 * everything an employee is assessed on is derived from those definitions here, so there is one source of truth.
 *
 * <pre>
 * Department --(Department Benchmark: target %)--> Competency --(Question bank)--> Employee assessment paper
 * </pre>
 */
@Service
public class AssessmentCatalogService {
    /** Most questions asked from one competency in a single attempt. */
    public static final int QUESTIONS_PER_COMPETENCY = 5;
    /** A competency with at least this many questions is considered fully covered. */
    public static final int RECOMMENDED_MIN_QUESTIONS = 3;

    private final AssessmentQuestionRepository questions;
    private final CompetencyRepository competencies;
    private final DepartmentRepository departments;
    private final RoleRequirementRepository requirements;
    private final AssessmentScoreRepository scores;
    private final UserRepository users;
    private final LearningProgressService learningProgress;

    public AssessmentCatalogService(AssessmentQuestionRepository questions, CompetencyRepository competencies,
            DepartmentRepository departments, RoleRequirementRepository requirements,
            AssessmentScoreRepository scores, UserRepository users, LearningProgressService learningProgress) {
        this.questions = questions;
        this.competencies = competencies;
        this.departments = departments;
        this.requirements = requirements;
        this.scores = scores;
        this.users = users;
        this.learningProgress = learningProgress;
    }

    // ------------------------------------------------------------------ question bank

    /** Returns an error message, or empty when the question is acceptable. */
    public Optional<String> validateQuestion(String competency, String text, List<String> options, Integer correctIndex) {
        if (blank(competency)) return Optional.of("Choose or enter a subject (competency) for the question.");
        if (competency.trim().length() > 120) return Optional.of("Subject names must be 120 characters or fewer.");
        if (blank(text)) return Optional.of("Question text is required.");
        if (text.trim().length() > 1000) return Optional.of("Question text must be 1000 characters or fewer.");
        if (options == null || options.size() != AssessmentQuestion.OPTION_COUNT) {
            return Optional.of("Provide exactly " + AssessmentQuestion.OPTION_COUNT + " answer options.");
        }
        Set<String> seen = new HashSet<>();
        for (String option : options) {
            if (blank(option)) return Optional.of("Every answer option needs text.");
            if (option.trim().length() > 400) return Optional.of("Answer options must be 400 characters or fewer.");
            if (!seen.add(option.trim().toLowerCase(Locale.ROOT))) return Optional.of("Answer options must be different from each other.");
        }
        if (correctIndex == null || correctIndex < 0 || correctIndex >= options.size()) {
            return Optional.of("Mark exactly one option as the correct answer.");
        }
        return Optional.empty();
    }

    /** Makes sure the subject exists in the competency list so benchmarks and dropdowns can offer it. */
    @Transactional
    public Competency ensureCompetency(String name, String category) {
        String clean = name.trim();
        return competencies.findByNameIgnoreCase(clean).map(existing -> {
            if (!existing.isActive()) {
                existing.setActive(true);
                return competencies.save(existing);
            }
            return existing;
        }).orElseGet(() -> {
            Competency created = new Competency();
            created.setName(clean);
            created.setCategory(blank(category) ? "General" : category.trim());
            created.setDescription("Assessed through the central question bank.");
            return competencies.save(created);
        });
    }

    public Map<String, Long> questionCounts() {
        Map<String, Long> counts = new HashMap<>();
        for (AssessmentQuestion question : questions.findByActiveTrueOrderByCompetencyAscIdAsc()) {
            counts.merge(RoleBenchmarkRules.key(question.getCompetency()), 1L, Long::sum);
        }
        return counts;
    }

    public static String statusFor(long questionCount) {
        if (questionCount <= 0) return "NO_QUESTIONS";
        if (questionCount < RECOMMENDED_MIN_QUESTIONS) return "NEEDS_MORE";
        return "READY";
    }

    // ------------------------------------------------------------------ HR overview

    /** Departments -> benchmarked subjects -> question coverage, plus the subject list with where each is used. */
    @Transactional(readOnly = true)
    public Map<String, Object> overview() {
        Map<String, Long> counts = questionCounts();
        List<String> departmentNames = departments.findAllByOrderByNameAsc().stream()
                .map(department -> department.getName().trim())
                .toList();
        Set<String> departmentKeys = departmentNames.stream()
                .map(RoleBenchmarkRules::key)
                .collect(Collectors.toSet());
        List<RoleRequirement> allBenchmarks = requirements.findAllByOrderByRoleNameAsc().stream()
                .filter(benchmark -> departmentKeys.contains(RoleBenchmarkRules.key(benchmark.getRoleName())))
                .toList();
        Map<String, List<RoleRequirement>> byRole = allBenchmarks.stream()
                .collect(Collectors.groupingBy(r -> RoleBenchmarkRules.key(r.getRoleName()), LinkedHashMap::new, Collectors.toList()));
        List<User> employees = users.findByRole("ROLE_EMPLOYEE").stream()
                .filter(u -> u.getStatus() == null || "APPROVED".equalsIgnoreCase(u.getStatus())).toList();

        Map<String, String> roleNames = new LinkedHashMap<>();
        departmentNames.forEach(name -> roleNames.put(RoleBenchmarkRules.key(name), name));

        Map<String, Set<String>> usedBy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<Map<String, Object>> departmentRows = new ArrayList<>();
        int ready = 0;
        int missing = 0;
        for (Map.Entry<String, String> role : roleNames.entrySet()) {
            List<RoleRequirement> benchmarks = byRole.getOrDefault(role.getKey(), List.of());
            List<Map<String, Object>> rows = new ArrayList<>();
            for (RoleRequirement benchmark : benchmarks) {
                long count = counts.getOrDefault(RoleBenchmarkRules.key(benchmark.getCompetency()), 0L);
                String status = statusFor(count);
                if ("NO_QUESTIONS".equals(status)) missing++;
                else ready++;
                usedBy.computeIfAbsent(benchmark.getCompetency().trim(), k -> new TreeSet<>(String.CASE_INSENSITIVE_ORDER)).add(role.getValue());
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("benchmarkId", benchmark.getId());
                row.put("competency", benchmark.getCompetency());
                row.put("requiredProficiency", benchmark.getRequiredProficiency());
                row.put("targetPercent", RoleBenchmarkRules.toPercent(benchmark.getRequiredProficiency()));
                row.put("questionCount", count);
                row.put("status", status);
                rows.add(row);
            }
            long members = employees.stream().filter(e -> role.getKey().equals(RoleBenchmarkRules.key(e.getDepartment()))).count();
            Map<String, Object> department = new LinkedHashMap<>();
            department.put("name", role.getValue());
            department.put("employeeCount", members);
            department.put("benchmarks", rows);
            departmentRows.add(department);
        }

        Map<String, Map<String, Object>> subjects = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Competency competency : competencies.findByActiveTrueOrderByNameAsc()) {
            subjects.put(competency.getName().trim(), subject(competency.getName().trim(), competency.getCategory(), counts, usedBy));
        }
        for (String name : usedBy.keySet()) subjects.putIfAbsent(name, subject(name, "General", counts, usedBy));
        for (AssessmentQuestion question : questions.findByActiveTrueOrderByCompetencyAscIdAsc()) {
            subjects.putIfAbsent(question.getCompetency().trim(), subject(question.getCompetency().trim(), "General", counts, usedBy));
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("departments", departmentRows.size());
        summary.put("subjects", subjects.size());
        summary.put("questions", questions.countByActiveTrue());
        summary.put("benchmarks", allBenchmarks.size());
        summary.put("benchmarksReady", ready);
        summary.put("benchmarksWithoutQuestions", missing);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("summary", summary);
        result.put("departments", departmentRows);
        result.put("subjects", new ArrayList<>(subjects.values()));
        result.put("recommendedMinQuestions", RECOMMENDED_MIN_QUESTIONS);
        result.put("questionsPerAttempt", QUESTIONS_PER_COMPETENCY);
        return result;
    }

    private Map<String, Object> subject(String name, String category, Map<String, Long> counts, Map<String, Set<String>> usedBy) {
        long count = counts.getOrDefault(RoleBenchmarkRules.key(name), 0L);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("name", name);
        row.put("category", category == null ? "General" : category);
        row.put("questionCount", count);
        row.put("status", statusFor(count));
        row.put("usedBy", new ArrayList<>(usedBy.getOrDefault(name, Set.of())));
        return row;
    }

    // ------------------------------------------------------------------ employee paper

    /** Builds the question paper for one employee from their department's benchmarks. Correct answers are never included. */
    @Transactional(readOnly = true)
    public Map<String, Object> paperFor(User employee) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("department", employee.getDepartment());
        Plan plan = planFor(employee);
        result.put("message", plan.message);
        result.put("competencies", plan.competencyRows());
        result.put("pending", plan.pending);
        if (plan.assessable.isEmpty()) {
            result.put("ready", false);
            result.put("questions", List.of());
            return result;
        }
        List<Map<String, Object>> paper = new ArrayList<>();
        for (Slot slot : plan.assessable) {
            List<AssessmentQuestion> pool = new ArrayList<>(slot.pool);
            Collections.shuffle(pool);
            for (AssessmentQuestion question : pool.subList(0, slot.ask())) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", question.getId());
                item.put("topic", slot.requirement.getCompetency());
                item.put("q", question.getQuestionText());
                item.put("options", new ArrayList<>(question.getOptions()));
                paper.add(item);
            }
        }
        result.put("ready", true);
        result.put("questions", paper);
        return result;
    }

    /** Grades a submission on the server, stores one score per competency and closes plans for met targets. */
    @Transactional
    public Map<String, Object> submit(User employee, Map<Long, Integer> answers) {
        Plan plan = planFor(employee);
        if (plan.assessable.isEmpty()) throw new IllegalArgumentException(plan.message);
        if (answers == null || answers.isEmpty()) throw new IllegalArgumentException("Answer the questions before submitting.");

        Map<Long, AssessmentQuestion> submitted = questions.findByIdInAndActiveTrue(answers.keySet()).stream()
                .collect(Collectors.toMap(AssessmentQuestion::getId, q -> q));
        if (submitted.size() != answers.size()) {
            throw new IllegalArgumentException("Some questions are no longer available. Reload the assessment and try again.");
        }

        Instant submittedAt = Instant.now();
        List<AssessmentScore> records = new ArrayList<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<String, Boolean> metTarget = new LinkedHashMap<>();
        Set<Long> used = new HashSet<>();

        for (Slot slot : plan.assessable) {
            int total = 0;
            int right = 0;
            for (AssessmentQuestion question : submitted.values()) {
                if (!RoleBenchmarkRules.key(question.getCompetency()).equals(RoleBenchmarkRules.key(slot.requirement.getCompetency()))) continue;
                Integer chosen = answers.get(question.getId());
                if (chosen == null || chosen < 0 || chosen >= question.getOptions().size()) {
                    throw new IllegalArgumentException("Every question needs one valid answer.");
                }
                used.add(question.getId());
                total++;
                if (chosen == question.getCorrectIndex()) right++;
            }
            if (total != slot.ask()) {
                throw new IllegalArgumentException("The assessment is incomplete for " + slot.requirement.getCompetency() + ". Reload and try again.");
            }
            int targetPercent = RoleBenchmarkRules.toPercent(slot.requirement.getRequiredProficiency());
            int targetAnswers = (int) Math.ceil(total * targetPercent / 100.0);
            AssessmentScore record = new AssessmentScore();
            record.setEmployeeEmail(employee.getEmail());
            record.setTopic(slot.requirement.getCompetency().trim());
            record.setRightAnswers(right);
            record.setTotalQuestions(total);
            record.setTargetAnswers(targetAnswers);
            record.setSubmittedAt(submittedAt);
            records.add(record);

            int percent = Math.round(right * 100f / total);
            boolean met = right >= targetAnswers;
            metTarget.put(record.getTopic(), met);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("topic", record.getTopic());
            row.put("right", right);
            row.put("total", total);
            row.put("target", targetAnswers);
            row.put("targetPercent", targetPercent);
            row.put("percent", percent);
            row.put("level", levelFor(percent));
            row.put("met", met);
            row.put("gapPercent", Math.max(0, targetPercent - percent));
            rows.add(row);
        }
        if (used.size() != answers.size()) {
            throw new IllegalArgumentException("Some answers do not belong to your assessment. Reload and try again.");
        }
        scores.saveAll(records);
        learningProgress.closePlansForMetTargets(employee.getEmail(), metTarget);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("message", "Assessment scores saved.");
        result.put("submittedAt", submittedAt);
        result.put("scores", rows);
        return result;
    }

    /** Score bands from the assessment guidance: Beginner 50, Intermediate 70, Advanced 90, Expert 95. */
    public static String levelFor(int percent) {
        if (percent >= 95) return "Expert";
        if (percent >= 90) return "Advanced";
        if (percent >= 70) return "Intermediate";
        if (percent >= 50) return "Beginner";
        return "Novice";
    }

    // ------------------------------------------------------------------ internals

    private Plan planFor(User employee) {
        Plan plan = new Plan();
        if (blank(employee.getDepartment())) {
            plan.message = "HR has not assigned you to a department yet, so there is no assessment for you. Ask HR to place you in a department.";
            return plan;
        }
        Map<String, List<RoleRequirement>> byRole = requirements.findAllByOrderByRoleNameAsc().stream()
                .collect(Collectors.groupingBy(r -> RoleBenchmarkRules.key(r.getRoleName())));
        List<RoleRequirement> matched = RoleBenchmarkRules.requirementsFor(employee, byRole);
        if (matched == null || matched.isEmpty()) {
            plan.message = "HR has not set department benchmarks for " + employee.getDepartment() + " yet. Your assessment appears once they do.";
            return plan;
        }
        Set<String> seen = new HashSet<>();
        for (RoleRequirement requirement : matched) {
            if (!seen.add(RoleBenchmarkRules.key(requirement.getCompetency()))) continue;
            List<AssessmentQuestion> pool = questions.findByActiveTrueAndCompetencyIgnoreCase(requirement.getCompetency().trim());
            if (pool.isEmpty()) plan.pending.add(requirement.getCompetency().trim());
            else plan.assessable.add(new Slot(requirement, pool));
        }
        if (plan.assessable.isEmpty()) {
            plan.message = "Benchmarks exist for " + employee.getDepartment() + ", but HR has not added questions for them yet.";
        } else {
            plan.message = "Your assessment covers the subjects HR benchmarked for " + employee.getDepartment() + ".";
        }
        return plan;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static final class Plan {
        String message = "";
        final List<Slot> assessable = new ArrayList<>();
        final List<String> pending = new ArrayList<>();

        List<Map<String, Object>> competencyRows() {
            return assessable.stream().map(slot -> {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", slot.requirement.getCompetency().trim());
                row.put("requiredProficiency", slot.requirement.getRequiredProficiency());
                row.put("targetPercent", RoleBenchmarkRules.toPercent(slot.requirement.getRequiredProficiency()));
                row.put("questionsAsked", slot.ask());
                return row;
            }).toList();
        }
    }

    private record Slot(RoleRequirement requirement, List<AssessmentQuestion> pool) {
        int ask() {
            return Math.min(pool.size(), QUESTIONS_PER_COMPETENCY);
        }
    }
}
