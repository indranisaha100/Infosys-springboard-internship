package com.knowledgegap.backend.service;

import com.knowledgegap.backend.model.AssessmentQuestion;
import com.knowledgegap.backend.model.Department;
import com.knowledgegap.backend.model.RoleRequirement;
import com.knowledgegap.backend.repository.AssessmentQuestionRepository;
import com.knowledgegap.backend.repository.DepartmentRepository;
import com.knowledgegap.backend.repository.RoleRequirementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Optional starter content that HR can load once: five departments, their subjects, MCQs and suggested benchmark
 * targets. Loading is additive and idempotent - anything that already exists is left untouched.
 */
@Service
public class StarterAssessmentPack {
    private record Q(String text, int correct, String... options) {}

    private record Subject(String name, int targetPercent, Q... questions) {}

    private record Dept(String name, String description, String category, Subject... subjects) {}

    private static final List<Dept> PACK = List.of(
            new Dept("Software Development", "Backend and general software engineering roles such as Java and Python developers.", "Technical",
                    new Subject("Java", 90,
                            new Q("Which keyword is used to inherit a class in Java?", 1, "implements", "extends", "inherits", "super"),
                            new Q("Which of the following is not a primitive data type in Java?", 2, "int", "boolean", "String", "char"),
                            new Q("Which method is the entry point of a Java application?", 2, "start()", "run()", "main()", "execute()")),
                    new Subject("Python", 70,
                            new Q("Which symbol is used for single-line comments in Python?", 1, "//", "#", "/*", "--"),
                            new Q("Which data structure stores key-value pairs in Python?", 2, "List", "Tuple", "Dictionary", "Set"),
                            new Q("What is the output of len(\"Hello\")?", 1, "4", "5", "6", "Error")),
                    new Subject("Data Structures & Algorithms", 70,
                            new Q("Which data structure follows LIFO?", 1, "Queue", "Stack", "Array", "Linked List"),
                            new Q("What is the time complexity of binary search?", 2, "O(n)", "O(n²)", "O(log n)", "O(1)"),
                            new Q("What is the time complexity of reading an array element by its index?", 3, "O(n)", "O(log n)", "O(n²)", "O(1)"))),
            new Dept("Frontend Development", "User interface roles such as React and UI developers.", "Technical",
                    new Subject("HTML & CSS", 90,
                            new Q("Which HTML tag is used to create a hyperlink?", 1, "img", "a", "link", "href"),
                            new Q("Which CSS property changes the text colour?", 2, "background", "font-size", "color", "text-style"),
                            new Q("Which CSS layout system is designed for one-dimensional layouts?", 1, "Grid", "Flexbox", "Table", "Float")),
                    new Subject("JavaScript", 90,
                            new Q("Which keyword declares a block-scoped variable that can be reassigned?", 1, "const", "let", "static", "final"),
                            new Q("Which method converts JSON text into a JavaScript object?", 1, "JSON.stringify()", "JSON.parse()", "JSON.convert()", "JSON.object()"),
                            new Q("Which operator checks both value and type equality?", 2, "==", "=", "===", "!=")),
                    new Subject("React.js", 70,
                            new Q("Which hook is used to manage state in a functional component?", 1, "useEffect", "useState", "useRef", "useMemo"),
                            new Q("What is JSX?", 1, "A database", "A JavaScript syntax extension", "A CSS framework", "A backend language"),
                            new Q("Which prop helps React identify elements in a list?", 2, "id", "className", "key", "ref"))),
            new Dept("Quality Assurance", "Testing roles such as QA and test engineers.", "Technical",
                    new Subject("Manual Testing", 90,
                            new Q("What is the primary purpose of software testing?", 1, "Increase coding speed", "Identify defects", "Design UI", "Reduce database size"),
                            new Q("What is regression testing?", 1, "Testing a new application only", "Testing existing functionality after changes", "Testing database backups", "Testing network speed"),
                            new Q("What is a test case?", 1, "A programming language", "A set of conditions and steps to verify functionality", "A database table", "A deployment tool")),
                    new Subject("Automation Testing", 70,
                            new Q("Which tool is commonly used for browser automation?", 0, "Selenium", "Photoshop", "Excel", "MySQL"),
                            new Q("What is the main advantage of automation testing?", 1, "Eliminates all bugs", "Repeats tests efficiently", "Removes developers", "Replaces requirements"),
                            new Q("Which language can be used with Selenium WebDriver?", 3, "Java", "Python", "JavaScript", "All of the above")),
                    new Subject("API Testing", 70,
                            new Q("Which HTTP method is generally used to retrieve data?", 1, "POST", "GET", "DELETE", "PATCH"),
                            new Q("What does HTTP status code 404 indicate?", 2, "Success", "Unauthorized", "Resource not found", "Server error"),
                            new Q("Which tool is commonly used for API testing?", 0, "Postman", "Figma", "Git", "VS Code"))),
            new Dept("Human Resources", "People operations roles such as HR executives and managers.", "Non-Technical",
                    new Subject("Recruitment & Selection", 90,
                            new Q("What is the first step in the recruitment process?", 1, "Employee termination", "Identifying job requirements", "Salary payment", "Performance appraisal"),
                            new Q("What is the purpose of an interview?", 0, "Evaluate candidate suitability", "Calculate company profit", "Assign leave", "Prepare invoices"),
                            new Q("What does a job description contain?", 1, "Employee bank details", "Roles and responsibilities", "Customer complaints", "Company tax records")),
                    new Subject("Employee Engagement", 70,
                            new Q("What is employee engagement?", 0, "Employee involvement and commitment toward work", "Employee attendance only", "Salary calculation", "Recruitment advertising"),
                            new Q("Which activity can improve employee engagement?", 1, "Ignoring feedback", "Recognition and appreciation", "Reducing communication", "Avoiding teamwork"),
                            new Q("Why are employee feedback surveys conducted?", 0, "To understand employee satisfaction", "To calculate taxes", "To remove employees", "To track sales")),
                    new Subject("Performance Management", 90,
                            new Q("What does KPI stand for?", 0, "Key Performance Indicator", "Key Project Information", "Knowledge Process Integration", "Key Personal Interview"),
                            new Q("What is the purpose of a performance appraisal?", 0, "Evaluate employee performance", "Manage inventory", "Create advertisements", "Process customer orders"),
                            new Q("What should a good performance goal be?", 2, "Unclear", "Impossible", "Specific and measurable", "Without a deadline"))),
            new Dept("Sales & Marketing", "Commercial roles such as sales executives and marketing managers.", "Business",
                    new Subject("Sales Management", 90,
                            new Q("What is the primary goal of sales management?", 0, "Increase product sales", "Design websites", "Manage employee leave", "Write software"),
                            new Q("What is a sales lead?", 0, "A potential customer", "A company employee", "A product invoice", "A payment receipt"),
                            new Q("What does conversion rate measure?", 0, "Percentage of leads that become customers", "Number of employees", "Company expenses", "Product manufacturing cost")),
                    new Subject("Digital Marketing", 70,
                            new Q("What does SEO stand for?", 0, "Search Engine Optimization", "Sales Engagement Operation", "Social Email Organization", "Search Engine Operation"),
                            new Q("Which platform is commonly used for web analytics?", 0, "Google Analytics", "MS Paint", "Notepad", "MySQL"),
                            new Q("What is the primary purpose of social media marketing?", 0, "Build brand awareness and engage audiences", "Manage payroll", "Develop databases", "Test software")),
                    new Subject("CRM", 70,
                            new Q("What does CRM stand for?", 0, "Customer Relationship Management", "Company Resource Monitoring", "Customer Revenue Measurement", "Corporate Risk Management"),
                            new Q("What is the primary purpose of CRM software?", 0, "Manage customer interactions and information", "Design graphics", "Compile code", "Manage employee attendance"),
                            new Q("What is customer retention?", 1, "Attracting only new customers", "Keeping existing customers", "Removing customer records", "Reducing product quality"))));

    private final DepartmentRepository departments;
    private final AssessmentQuestionRepository questions;
    private final RoleRequirementRepository requirements;
    private final AssessmentCatalogService catalog;

    public StarterAssessmentPack(DepartmentRepository departments, AssessmentQuestionRepository questions,
            RoleRequirementRepository requirements, AssessmentCatalogService catalog) {
        this.departments = departments;
        this.questions = questions;
        this.requirements = requirements;
        this.catalog = catalog;
    }

    @Transactional
    public Map<String, Integer> apply(boolean includeBenchmarks, String actor) {
        int newDepartments = 0;
        int newQuestions = 0;
        int newBenchmarks = 0;
        for (Dept dept : PACK) {
            if (departments.findByNameIgnoreCase(dept.name()).isEmpty()) {
                Department department = new Department();
                department.setName(dept.name());
                department.setDescription(dept.description());
                departments.save(department);
                newDepartments++;
            }
            for (Subject subject : dept.subjects()) {
                catalog.ensureCompetency(subject.name(), dept.category());
                for (Q item : subject.questions()) {
                    if (questions.existsByCompetencyIgnoreCaseAndQuestionTextIgnoreCaseAndActiveTrue(subject.name(), item.text())) continue;
                    AssessmentQuestion question = new AssessmentQuestion();
                    question.setCompetency(subject.name());
                    question.setQuestionText(item.text());
                    question.setOptions(new ArrayList<>(Arrays.asList(item.options())));
                    question.setCorrectIndex(item.correct());
                    question.setCreatedAt(Instant.now());
                    question.setCreatedBy(actor);
                    questions.save(question);
                    newQuestions++;
                }
                if (includeBenchmarks && !benchmarkExists(dept.name(), subject.name())) {
                    RoleRequirement benchmark = new RoleRequirement();
                    benchmark.setRoleName(dept.name());
                    benchmark.setCompetency(subject.name());
                    benchmark.setRequiredProficiency(subject.targetPercent() + "%");
                    requirements.save(benchmark);
                    newBenchmarks++;
                }
            }
        }
        Map<String, Integer> result = new LinkedHashMap<>();
        result.put("departments", newDepartments);
        result.put("questions", newQuestions);
        result.put("benchmarks", newBenchmarks);
        return result;
    }

    private boolean benchmarkExists(String role, String competency) {
        return requirements.findAllByOrderByRoleNameAsc().stream().anyMatch(existing ->
                existing.getRoleName().trim().equalsIgnoreCase(role) && existing.getCompetency().trim().equalsIgnoreCase(competency));
    }
}
