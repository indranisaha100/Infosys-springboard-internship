package com.knowledgegap.backend.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AssessmentPdfParserTest {
    @Test
    void parsesFourOptionQuestionWithInlineAnswer() {
        var result = AssessmentPdfParser.parseText("""
                Question 1: Which language runs on the JVM?
                A) Java
                B) HTML
                C) CSS
                D) SQL
                Correct answer is A
                """);

        assertEquals(1, result.questions().size());
        assertEquals("Which language runs on the JVM?", result.questions().get(0).questionText());
        assertEquals(0, result.questions().get(0).correctIndex());
    }

    @Test
    void usesAnswerKeyAndReportsIncompleteQuestions() {
        var result = AssessmentPdfParser.parseText("""
                1. Which number is even?
                A) One
                B) Two
                C) Three
                D) Five
                2. Incomplete question
                A) First
                Answer Key:
                1. B
                """);

        assertEquals(1, result.questions().size());
        assertEquals(1, result.questions().get(0).correctIndex());
        assertTrue(result.warnings().stream().anyMatch(warning -> warning.contains("Question 2")));
    }

    @Test
    void removesPageFooterFromLastOption() {
        var result = AssessmentPdfParser.parseText("""
                Q30. What is software maintenance?
                A. Only initial coding
                B. Modifying software after delivery to fix or improve it
                C. Deleting the application
                D. Writing requirements only Software Development MCQ Paper Page 4
                Answer: B. Modifying software after delivery to fix or improve it
                """);

        assertEquals(1, result.questions().size());
        assertEquals("Writing requirements only", result.questions().get(0).options().get(3));
        assertEquals(1, result.questions().get(0).correctIndex());
    }

    @Test
    void ignoresStandalonePageFooter() {
        var result = AssessmentPdfParser.parseText("""
                Q1. Which language runs on the JVM?
                A) Java
                B) HTML
                C) CSS
                D) SQL
                Answer: A
                Software Development – MCQ with Answers Page 1
                """);

        assertEquals(1, result.questions().size());
        assertEquals("SQL", result.questions().get(0).options().get(3));
    }
}
