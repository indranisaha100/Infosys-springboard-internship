package com.knowledgegap.backend.controller;

import com.knowledgegap.backend.model.User;
import com.knowledgegap.backend.repository.UserRepository;
import com.knowledgegap.backend.security.JwtTokenProvider;
import com.knowledgegap.backend.service.AssessmentCatalogService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Employee side of the central assessment. The paper is built from the benchmarks of the employee's department and
 * graded here, so neither the questions that count nor the correct answers are decided by the browser.
 */
@RestController
@RequestMapping("/api/employee/assessment")
public class EmployeeAssessmentController {
    private final AssessmentCatalogService catalog;
    private final UserRepository users;
    private final JwtTokenProvider tokens;

    public EmployeeAssessmentController(AssessmentCatalogService catalog, UserRepository users, JwtTokenProvider tokens) {
        this.catalog = catalog;
        this.users = users;
        this.tokens = tokens;
    }

    @GetMapping("/paper")
    public ResponseEntity<?> paper(@RequestHeader(value = "Authorization", required = false) String auth) {
        Optional<User> employee = employee(auth);
        if (employee.isEmpty()) return unauthorized();
        return ResponseEntity.ok(catalog.paperFor(employee.get()));
    }

    /** Body: { "answers": { "<questionId>": <selectedOptionIndex>, ... } } */
    @PostMapping("/submit")
    public ResponseEntity<?> submit(@RequestHeader(value = "Authorization", required = false) String auth,
            @RequestBody(required = false) Map<String, Object> body) {
        Optional<User> employee = employee(auth);
        if (employee.isEmpty()) return unauthorized();
        Map<Long, Integer> answers = new HashMap<>();
        if (body != null && body.get("answers") instanceof Map<?, ?> raw) {
            try {
                for (Map.Entry<?, ?> entry : raw.entrySet()) {
                    if (!(entry.getValue() instanceof Number choice)) throw new NumberFormatException();
                    answers.put(Long.valueOf(entry.getKey().toString()), choice.intValue());
                }
            } catch (NumberFormatException exception) {
                return bad("Answers must map question ids to the selected option number.");
            }
        }
        try {
            return ResponseEntity.ok(catalog.submit(employee.get(), answers));
        } catch (IllegalArgumentException exception) {
            return bad(exception.getMessage());
        }
    }

    private Optional<User> employee(String auth) {
        if (auth == null || !auth.startsWith("Bearer ")) return Optional.empty();
        String token = auth.substring(7);
        if (!tokens.validateToken(token)) return Optional.empty();
        try {
            return users.findByEmail(tokens.getEmailFromJWT(token)).filter(user -> "ROLE_EMPLOYEE".equals(user.getRole()));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

    private ResponseEntity<?> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "A valid employee session is required."));
    }

    private ResponseEntity<?> bad(String message) {
        return ResponseEntity.badRequest().body(Map.of("message", message));
    }
}
