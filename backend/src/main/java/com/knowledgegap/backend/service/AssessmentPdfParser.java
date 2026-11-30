package com.knowledgegap.backend.service;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.concurrent.TimeUnit;

@Service
public class AssessmentPdfParser {
    private static final int MAX_PDF_PAGES = 100;
    private static final int MAX_OCR_PAGES = 30;
    private static final int MAX_QUESTIONS = 200;
    private static final long OCR_TIMEOUT_SECONDS = 45;
    private static final Pattern QUESTION_LINE = Pattern.compile(
            "^\\s*(?:Q(?:uestion)?\\s*)?(\\d{1,4})\\s*[.):]\\s*(.*?)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern OPTION_LINE = Pattern.compile(
            "^\\s*(?:\\(([A-D])\\)|([A-D])\\s*[).:-])\\s*(.*?)\\s*$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INLINE_ANSWER = Pattern.compile(
            "^\\s*(?:correct\\s+)?(?:answer|ans)\\s*(?:(?:is\\s+)?[:=\\-]\\s*|(?:is\\s+)?)(?:option\\s+)?\\(?([A-D])\\)?(?:[.)\\s].*)?$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ANSWER_KEY_HEADER = Pattern.compile(
            "^\\s*(?:(?:correct\\s+)?answer\\s+key|answer\\s+sheet|answer\\s+list|answers)\\s*[:\\-]?\\s*(.*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern ANSWER_KEY_ENTRY = Pattern.compile(
            "(?:Q\\s*)?(\\d{1,4})\\s*(?:[.)\\-:]|\\s)\\s*\\(?([A-D])\\)?\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PAGE_FOOTER_SUFFIX = Pattern.compile(
            "(?i)\\s+(?:Software\\s+Development\\s*[\\u2013\\u2014-]?\\s*)?MCQ"
                    + "(?:\\s+(?:Question\\s+)?Paper)?(?:\\s+with\\s+Answers)?\\s+Page\\s+\\d+\\s*$");
    private static final Pattern PAGE_FOOTER_LINE = Pattern.compile(
            "(?i)^\\s*(?:Software\\s+Development\\s*[\\u2013\\u2014-]?\\s*)?MCQ"
                    + "(?:\\s+(?:Question\\s+)?Paper)?(?:\\s+with\\s+Answers)?\\s+Page\\s+\\d+\\s*$");

    @Value("${TESSERACT_CMD:tesseract}")
    private String tesseractCommand;

    public ParseResult parse(byte[] pdfBytes) throws IOException {
        if (pdfBytes == null || pdfBytes.length < 5
                || pdfBytes[0] != '%' || pdfBytes[1] != 'P' || pdfBytes[2] != 'D'
                || pdfBytes[3] != 'F' || pdfBytes[4] != '-') {
            throw new IllegalArgumentException("The uploaded file is not a valid PDF.");
        }

        try (PDDocument document = Loader.loadPDF(pdfBytes)) {
            int pageCount = document.getNumberOfPages();
            if (pageCount == 0) throw new IllegalArgumentException("The PDF has no pages.");
            if (pageCount > MAX_PDF_PAGES) {
                throw new IllegalArgumentException("PDFs are limited to " + MAX_PDF_PAGES + " pages.");
            }

            StringBuilder extracted = new StringBuilder();
            int ocrPages = 0;
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            PDFRenderer renderer = new PDFRenderer(document);
            for (int page = 1; page <= pageCount; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                extracted.append('\n');
                if (hasReadableText(pageText)) {
                    extracted.append(pageText);
                } else {
                    if (++ocrPages > MAX_OCR_PAGES) {
                        throw new IllegalArgumentException("OCR is limited to " + MAX_OCR_PAGES + " scanned pages per PDF.");
                    }
                    BufferedImage image = renderer.renderImageWithDPI(page - 1, 220);
                    extracted.append(recognizeText(image, page));
                }
                if (extracted.length() > 2_000_000) {
                    throw new IllegalArgumentException("Extracted PDF text is too large to process.");
                }
            }

            ParseResult parsed = parseText(extracted.toString());
            return new ParseResult(parsed.questions(), parsed.warnings(), pageCount, ocrPages);
        } catch (InvalidPasswordException exception) {
            throw new IllegalArgumentException("Password-protected PDFs are not supported.");
        }
    }

    static ParseResult parseText(String text) {
        List<QuestionDraft> drafts = new ArrayList<>();
        Map<Integer, Integer> answerKey = new HashMap<>();
        List<String> warnings = new ArrayList<>();
        QuestionDraft current = null;
        boolean readingAnswerKey = false;

        for (String rawLine : text.split("\\R")) {
            for (String line : splitInlineOptions(rawLine)) {
                String value = PAGE_FOOTER_SUFFIX.matcher(line).replaceFirst("").trim();
                if (value.isEmpty()) continue;
                if (PAGE_FOOTER_LINE.matcher(value).matches()) continue;

                if (readingAnswerKey) {
                    collectAnswerKey(value, answerKey);
                    continue;
                }

                Matcher inlineAnswer = INLINE_ANSWER.matcher(value);
                if (inlineAnswer.matches() && current != null) {
                    current.correctIndex = letterIndex(inlineAnswer.group(1));
                    continue;
                }

                Matcher answerHeader = ANSWER_KEY_HEADER.matcher(value);
                if (answerHeader.matches()) {
                    readingAnswerKey = true;
                    collectAnswerKey(answerHeader.group(1), answerKey);
                    continue;
                }

                Matcher questionLine = QUESTION_LINE.matcher(value);
                if (questionLine.matches()) {
                    if (drafts.size() >= MAX_QUESTIONS) {
                        throw new IllegalArgumentException("PDFs are limited to " + MAX_QUESTIONS + " questions.");
                    }
                    current = new QuestionDraft(Integer.parseInt(questionLine.group(1)), questionLine.group(2));
                    drafts.add(current);
                    continue;
                }

                Matcher optionLine = OPTION_LINE.matcher(value);
                if (optionLine.matches()) {
                    if (current == null) {
                        warnings.add("An answer option before the first numbered question was ignored.");
                    } else {
                        current.options.add(optionLine.group(3).trim());
                    }
                    continue;
                }

                if (current != null) current.appendContinuation(value);
            }
        }

        List<ParsedQuestion> questions = new ArrayList<>();
        for (QuestionDraft draft : drafts) {
            int correctIndex = draft.correctIndex != null
                    ? draft.correctIndex
                    : answerKey.getOrDefault(draft.number, -1);
            if (draft.questionText().isBlank() || draft.options.size() != 4
                    || draft.options.stream().anyMatch(String::isBlank) || correctIndex < 0 || correctIndex >= 4) {
                warnings.add("Question " + draft.number + " was not imported: it needs question text, four options, and a correct answer.");
                continue;
            }
            questions.add(new ParsedQuestion(draft.number, draft.questionText(), List.copyOf(draft.options), correctIndex));
        }
        if (questions.isEmpty() && warnings.isEmpty()) {
            warnings.add("No numbered four-option questions with an answer key were detected.");
        }
        return new ParseResult(List.copyOf(questions), List.copyOf(warnings), 0, 0);
    }

    private String recognizeText(BufferedImage image, int page) throws IOException {
        if (tesseractCommand == null || tesseractCommand.isBlank()) {
            throw new IllegalArgumentException("Scanned pages were found, but Tesseract OCR is not configured.");
        }
        Path directory = Files.createTempDirectory("assessment-ocr-");
        try {
            Path imageFile = directory.resolve("page.png");
            Path outputBase = directory.resolve("recognized");
            Path errorFile = directory.resolve("tesseract-error.txt");
            if (!ImageIO.write(image, "png", imageFile.toFile())) {
                throw new IllegalArgumentException("Could not prepare scanned PDF page " + page + " for OCR.");
            }

            Process process;
            try {
                process = new ProcessBuilder(tesseractCommand, imageFile.toString(), outputBase.toString(),
                        "-l", "eng", "--psm", "6")
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .redirectError(errorFile.toFile())
                        .start();
            } catch (IOException exception) {
                throw new IllegalArgumentException("Scanned pages were found, but Tesseract OCR is unavailable. Install it or set TESSERACT_CMD.");
            }

            try {
                if (!process.waitFor(OCR_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                    throw new IllegalArgumentException("OCR timed out while processing PDF page " + page + ".");
                }
            } catch (InterruptedException exception) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
                throw new IllegalArgumentException("OCR was interrupted while processing PDF page " + page + ".");
            }
            if (process.exitValue() != 0) {
                throw new IllegalArgumentException("Tesseract could not read scanned PDF page " + page + ". Check the OCR installation and English language data.");
            }

            Path outputFile = directory.resolve("recognized.txt");
            if (!Files.exists(outputFile)) {
                throw new IllegalArgumentException("Tesseract produced no text for PDF page " + page + ".");
            }
            return Files.readString(outputFile, StandardCharsets.UTF_8);
        } finally {
            deleteTemporaryDirectory(directory);
        }
    }

    private void deleteTemporaryDirectory(Path directory) throws IOException {
        try (Stream<Path> paths = Files.walk(directory)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        }
    }

    private static boolean hasReadableText(String text) {
        return text != null && text.codePoints().filter(Character::isLetterOrDigit).count() >= 30;
    }

    private static List<String> splitInlineOptions(String line) {
        return List.of(line.split("\\s+(?=(?:\\([A-D]\\)|[A-D][).:-])\\s+)", -1));
    }

    private static void collectAnswerKey(String line, Map<Integer, Integer> answerKey) {
        Matcher matcher = ANSWER_KEY_ENTRY.matcher(line);
        while (matcher.find()) {
            answerKey.put(Integer.parseInt(matcher.group(1)), letterIndex(matcher.group(2)));
        }
    }

    private static int letterIndex(String letter) {
        return letter.toUpperCase(Locale.ROOT).charAt(0) - 'A';
    }

    public record ParsedQuestion(int number, String questionText, List<String> options, int correctIndex) {}

    public record ParseResult(List<ParsedQuestion> questions, List<String> warnings, int pageCount, int ocrPageCount) {}

    private static final class QuestionDraft {
        private final int number;
        private final StringBuilder text;
        private final List<String> options = new ArrayList<>();
        private Integer correctIndex;

        private QuestionDraft(int number, String text) {
            this.number = number;
            this.text = new StringBuilder(text);
        }

        private void appendContinuation(String line) {
            if (options.isEmpty()) {
                if (!text.isEmpty()) text.append(' ');
                text.append(line);
            } else {
                int last = options.size() - 1;
                options.set(last, options.get(last) + " " + line);
            }
        }

        private String questionText() {
            return text.toString().trim();
        }
    }
}
