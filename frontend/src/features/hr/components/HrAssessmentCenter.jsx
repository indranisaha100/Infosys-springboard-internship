import { useCallback, useEffect, useMemo, useState } from "react";
import { request } from "../../../shared/services/api";

const inputClass = "mt-2 w-full rounded-lg border border-slate-200 bg-white px-3 text-xs font-normal outline-none focus:border-[#50C878]";
const LETTERS = ["A", "B", "C", "D"];
const CATEGORIES = ["Technical", "Non-Technical", "Business", "General"];
const emptyForm = { competency: "", category: "General", questionText: "", options: ["", "", "", ""], correctIndex: 0 };

const STATUS = {
  READY: { label: "Ready", className: "bg-emerald-50 text-emerald-700" },
  NEEDS_MORE: { label: "Add more questions", className: "bg-amber-50 text-amber-700" },
  NO_QUESTIONS: { label: "No questions", className: "bg-rose-50 text-rose-700" },
};

function message(error) {
  return error instanceof Error ? error.message.replace(/^HTTP \d+: /, "") : "The request failed.";
}

function StatusBadge({ status }) {
  const style = STATUS[status] || STATUS.NO_QUESTIONS;
  return <span className={`rounded-full px-2 py-1 text-[10px] font-semibold ${style.className}`}>{style.label}</span>;
}

/**
 * HR control room for the central assessment system. Benchmarks decide which subjects each department is assessed on;
 * this page shows whether those subjects have questions and lets HR grow the shared question bank.
 */
export default function HrAssessmentCenter({ onChanged, onOpenBenchmarks, initialSelection }) {
  const [overview, setOverview] = useState(null);
  const [bank, setBank] = useState([]);
  const [filter, setFilter] = useState("");
  const [form, setForm] = useState(emptyForm);
  const [editingId, setEditingId] = useState(null);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [uploadBusy, setUploadBusy] = useState(false);
  const [uploadSelection, setUploadSelection] = useState({
    department: initialSelection?.department || "",
    subject: initialSelection?.subject || "",
  });
  const [pdfFile, setPdfFile] = useState(null);
  const [fileInputKey, setFileInputKey] = useState(0);
  const [paperReview, setPaperReview] = useState(null);
  const [savedSubject, setSavedSubject] = useState("");
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");

  const load = useCallback(async () => {
    try {
      const [summary, questions] = await Promise.all([
        request("/hr/assessment/overview"),
        request("/hr/assessment/questions"),
      ]);
      setOverview(summary);
      setBank(questions || []);
      setError("");
    } catch (loadError) {
      setError(message(loadError));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const subjects = overview?.subjects || [];
  const visibleQuestions = useMemo(
    () => bank.filter((question) => !filter || question.competency.toLowerCase() === filter.toLowerCase()),
    [bank, filter],
  );
  const knownSubject = subjects.find((subject) => subject.name.toLowerCase() === form.competency.trim().toLowerCase());
  const selectedDepartment = (overview?.departments || []).find(
    (department) => department.name.toLowerCase() === uploadSelection.department.toLowerCase(),
  );
  const benchmarkSubjects = selectedDepartment?.benchmarks || [];
  const selectedBenchmark = benchmarkSubjects.find(
    (benchmark) => benchmark.competency.toLowerCase() === uploadSelection.subject.toLowerCase(),
  );
  const canSaveReviewedQuestions = Boolean(
    paperReview?.questions?.length
    && selectedDepartment
    && selectedBenchmark
    && paperReview.questions.every((question) => (
      question.questionText?.trim()
      && question.options?.length === 4
      && question.options.every((option) => option?.trim())
      && Number.isInteger(question.correctIndex)
      && question.correctIndex >= 0
      && question.correctIndex < 4
    )),
  );

  function setOption(position, value) {
    setForm((current) => ({ ...current, options: current.options.map((option, i) => (i === position ? value : option)) }));
  }

  function startEdit(question) {
    setEditingId(question.id);
    setForm({ competency: question.competency, category: "General", questionText: question.questionText, options: [...question.options], correctIndex: question.correctIndex });
    setSuccess("");
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  function resetForm(keepSubject) {
    setEditingId(null);
    setForm({ ...emptyForm, competency: keepSubject ? form.competency : "", category: keepSubject ? form.category : "General" });
  }

  async function saveQuestion(event) {
    event.preventDefault();
    setBusy(true);
    setSavedSubject("");
    setError("");
    setSuccess("");
    try {
      await request(editingId ? `/hr/assessment/questions/${editingId}` : "/hr/assessment/questions", {
        method: editingId ? "PUT" : "POST",
        body: JSON.stringify({
          competency: form.competency.trim(),
          category: form.category,
          questionText: form.questionText.trim(),
          options: form.options.map((option) => option.trim()),
          correctIndex: form.correctIndex,
        }),
      });
      setSuccess(editingId ? "Question updated." : "Question added to the central bank. It is used for every department benchmarked on this subject.");
      resetForm(!editingId);
      await load();
      onChanged?.();
    } catch (saveError) {
      setError(message(saveError));
    } finally {
      setBusy(false);
    }
  }

  async function removeQuestion(question) {
    if (!window.confirm("Delete this question from the question bank?")) return;
    setSavedSubject("");
    setError("");
    setSuccess("");
    try {
      await request(`/hr/assessment/questions/${question.id}`, { method: "DELETE" });
      if (editingId === question.id) resetForm(false);
      setSuccess("Question deleted.");
      await load();
      onChanged?.();
    } catch (deleteError) {
      setError(message(deleteError));
    }
  }

  async function loadStarterPack() {
    if (!window.confirm("Load the starter pack? It adds five departments, 15 subjects with sample questions and suggested benchmark targets. Existing items are never changed.")) return;
    setBusy(true);
    setSavedSubject("");
    setError("");
    setSuccess("");
    try {
      const result = await request("/hr/assessment/starter-pack", { method: "POST", body: JSON.stringify({ includeBenchmarks: true }) });
      setOverview(result.overview);
      const added = result.added || {};
      setSuccess(`Starter pack loaded: ${added.departments || 0} departments, ${added.questions || 0} questions, ${added.benchmarks || 0} benchmarks added.`);
      await load();
      onChanged?.();
    } catch (packError) {
      setError(message(packError));
    } finally {
      setBusy(false);
    }
  }

  function updateReviewQuestion(index, change) {
    setPaperReview((current) => ({
      ...current,
      questions: current.questions.map((question, questionIndex) => (
        questionIndex === index ? { ...question, ...change } : question
      )),
    }));
  }

  async function parseQuestionPaper(event) {
    event.preventDefault();
    if (!pdfFile || !selectedDepartment || !selectedBenchmark) return;
    setUploadBusy(true);
    setSavedSubject("");
    setError("");
    setSuccess("");
    try {
      const body = new FormData();
      body.append("pdf", pdfFile);
      const result = await request("/hr/assessment/questions/parse-pdf", { method: "POST", body });
      setPaperReview(result);
      if (!result.questions?.length) setError("No complete multiple-choice questions were extracted. Try a clearer PDF or add questions manually.");
    } catch (parseError) {
      setError(message(parseError));
      setPaperReview(null);
    } finally {
      setUploadBusy(false);
    }
  }

  async function saveReviewedQuestions() {
    if (!canSaveReviewedQuestions || !selectedDepartment || !selectedBenchmark) return;
    setUploadBusy(true);
    setError("");
    setSuccess("");
    try {
      const result = await request("/hr/assessment/questions/import", {
        method: "POST",
        body: JSON.stringify({
          department: selectedDepartment.name,
          competency: selectedBenchmark.competency,
          category: subjects.find((subject) => subject.name.toLowerCase() === selectedBenchmark.competency.toLowerCase())?.category || "General",
          questions: paperReview.questions.map(({ questionText, options, correctIndex }) => ({
            questionText,
            options,
            correctIndex,
          })),
        }),
      });
      setSuccess(`${result.saved ?? paperReview.questions.length} reviewed question${(result.saved ?? paperReview.questions.length) === 1 ? "" : "s"} added to the shared ${selectedBenchmark.competency} question bank.`);
      setSavedSubject(selectedBenchmark.competency);
      setPaperReview(null);
      setPdfFile(null);
      setFileInputKey((key) => key + 1);
      await load();
      onChanged?.();
    } catch (saveError) {
      setError(message(saveError));
    } finally {
      setUploadBusy(false);
    }
  }

  function showSavedQuestions() {
    setFilter(savedSubject);
    document.getElementById("assessment-question-bank")?.scrollIntoView({ behavior: "smooth", block: "start" });
  }

  if (loading) return <p className="rounded-xl border border-[#A3E4D7] bg-white p-6 text-sm text-slate-500">Loading skill assessment…</p>;

  const summary = overview?.summary || {};
  const cards = [
    ["Departments", summary.departments],
    ["Subjects", summary.subjects],
    ["Questions in bank", summary.questions],
    ["Benchmarks ready", `${summary.benchmarksReady ?? 0}/${summary.benchmarks ?? 0}`],
  ];

  return (
    <section className="space-y-5">
      <div className="rounded-2xl border border-[#A3E4D7] bg-white p-5">
        <div className="flex flex-wrap items-start justify-between gap-3">
          <div className="max-w-2xl">
            <h2 className="m-0 text-lg font-semibold text-[#0F5257]">Skill assessment</h2>
            <p className="mt-1 text-xs text-slate-500">
              One central system: HR creates department benchmarks, and employees are assessed only on the subjects benchmarked for their department.
              Questions live in a shared bank per subject, so a benchmark works for every department that uses that subject. Employees see their questions and results; only HR sees the correct answers.
            </p>
          </div>
          <button onClick={loadStarterPack} disabled={busy} className="rounded-lg bg-slate-100 px-4 py-3 text-xs font-semibold text-slate-700 disabled:opacity-60">Load starter pack</button>
        </div>
        {error && <p role="alert" className="mt-3 rounded-lg bg-rose-50 px-3 py-2 text-xs text-rose-700">{error}</p>}
        {success && (
          <div role="status" className="mt-3 flex flex-wrap items-center gap-3 rounded-lg bg-[#E8F8F5] px-3 py-2 text-xs text-[#0F5257]">
            <span>{success}</span>
            {savedSubject && <button type="button" onClick={showSavedQuestions} className="font-semibold underline">Review saved questions</button>}
          </div>
        )}
        <div className="mt-4 grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
          {cards.map(([label, value]) => (
            <div key={label} className="rounded-xl bg-[#f4fbf8] p-4">
              <small className="block text-[10px] font-semibold uppercase tracking-wide text-slate-400">{label}</small>
              <strong className="mt-1 block text-2xl text-[#0F5257]">{value ?? 0}</strong>
            </div>
          ))}
        </div>
        {summary.benchmarksWithoutQuestions > 0 && (
          <p className="mb-0 mt-3 rounded-lg bg-amber-50 px-3 py-2 text-xs text-amber-800">
            {summary.benchmarksWithoutQuestions} benchmark{summary.benchmarksWithoutQuestions === 1 ? " has" : "s have"} no questions yet. Employees cannot be assessed on those subjects until you add questions below.
          </p>
        )}
      </div>

      <div className="rounded-2xl border border-[#A3E4D7] bg-white p-5">
        <h3 className="m-0 text-base font-semibold text-[#0F5257]">Upload a question paper</h3>
        <p className="mt-1 text-xs text-slate-500">
          Upload a PDF for a benchmarked department subject. Text is extracted locally, with OCR for scanned pages. Review and correct every extracted question and answer before adding it to the shared subject bank.
        </p>
        <form onSubmit={parseQuestionPaper} className="mt-4 grid gap-3 rounded-xl bg-[#f4fbf8] p-4 md:grid-cols-3">
          <label className="text-xs font-semibold text-slate-600">Department
            <select
              required
              value={uploadSelection.department}
              onChange={(event) => {
                setUploadSelection({ department: event.target.value, subject: "" });
                setPaperReview(null);
              }}
              className={`${inputClass} h-10`}
            >
              <option value="">Select a department</option>
              {(overview?.departments || []).map((department) => <option key={department.name} value={department.name}>{department.name}</option>)}
            </select>
          </label>
          <label className="text-xs font-semibold text-slate-600">Benchmarked subject
            <select
              required
              disabled={!selectedDepartment || !benchmarkSubjects.length}
              value={uploadSelection.subject}
              onChange={(event) => {
                setUploadSelection((current) => ({ ...current, subject: event.target.value }));
                setPaperReview(null);
              }}
              className={`${inputClass} h-10 disabled:bg-slate-50`}
            >
              <option value="">Select a subject</option>
              {benchmarkSubjects.map((benchmark) => <option key={benchmark.benchmarkId} value={benchmark.competency}>{benchmark.competency}</option>)}
            </select>
          </label>
          <label className="text-xs font-semibold text-slate-600">Question paper (PDF)
            <input
              key={fileInputKey}
              required
              type="file"
              accept="application/pdf,.pdf"
              onChange={(event) => {
                setPdfFile(event.target.files?.[0] || null);
                setPaperReview(null);
              }}
              className={`${inputClass} h-10 py-2`}
            />
          </label>
          <div className="flex flex-wrap items-center gap-3 md:col-span-3">
            <button disabled={uploadBusy || !selectedBenchmark || !pdfFile} className="rounded-lg bg-[#0F5257] px-4 py-3 text-xs font-semibold text-white disabled:opacity-60">
              {uploadBusy ? "Processing…" : "Extract questions"}
            </button>
            {selectedDepartment && !benchmarkSubjects.length && (
              <span className="text-xs text-amber-700">
                This department has no benchmarked subjects yet.{" "}
                {onOpenBenchmarks && <button type="button" onClick={onOpenBenchmarks} className="font-semibold underline">Create a department benchmark</button>}
              </span>
            )}
          </div>
        </form>

        {paperReview && (
          <div className="mt-4 space-y-3">
            <div className="rounded-lg bg-[#f4fbf8] p-3 text-xs text-slate-600">
              Extracted {paperReview.questions?.length || 0} question{paperReview.questions?.length === 1 ? "" : "s"}
              {paperReview.ocrPageCount ? ` · OCR used on ${paperReview.ocrPageCount} scanned page${paperReview.ocrPageCount === 1 ? "" : "s"}` : ""}.
              {" "}Verify question wording, all four options, and the correct answer. Nothing is saved until you confirm below.
              {!!paperReview.warnings?.length && (
                <ul className="mb-0 mt-2 list-disc space-y-1 pl-5 text-amber-800">
                  {paperReview.warnings.map((warning, index) => <li key={`${index}-${warning}`}>{warning}</li>)}
                </ul>
              )}
            </div>
            {paperReview.questions?.map((question, index) => (
              <article key={`${question.number ?? "question"}-${index}`} className="rounded-xl border border-slate-100 p-4">
                <div className="flex items-start justify-between gap-3">
                  <label className="flex-1 text-xs font-semibold text-slate-600">
                    Question {question.number ?? index + 1}
                    <textarea
                      required
                      maxLength={1000}
                      rows={2}
                      value={question.questionText}
                      onChange={(event) => updateReviewQuestion(index, { questionText: event.target.value })}
                      className={`${inputClass} py-2`}
                    />
                  </label>
                  <button
                    type="button"
                    onClick={() => setPaperReview((current) => ({ ...current, questions: current.questions.filter((_, questionIndex) => questionIndex !== index) }))}
                    className="mt-5 text-xs font-semibold text-rose-700"
                  >
                    Remove
                  </button>
                </div>
                <fieldset className="mt-3 grid gap-2 md:grid-cols-2">
                  <legend className="mb-2 text-xs font-semibold text-slate-600">Confirm the correct answer</legend>
                  {(question.options || []).map((option, position) => (
                    <label key={position} className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs">
                      <input
                        type="radio"
                        name={`review-correct-${index}`}
                        checked={question.correctIndex === position}
                        onChange={() => updateReviewQuestion(index, { correctIndex: position })}
                        aria-label={`Option ${LETTERS[position]} is correct for question ${question.number ?? index + 1}`}
                      />
                      <span className="font-semibold text-slate-500">{LETTERS[position]}</span>
                      <input
                        required
                        maxLength={400}
                        value={option}
                        onChange={(event) => updateReviewQuestion(index, {
                          options: question.options.map((currentOption, optionIndex) => optionIndex === position ? event.target.value : currentOption),
                        })}
                        placeholder={`Option ${LETTERS[position]}`}
                        className="min-w-0 flex-1 bg-transparent outline-none"
                      />
                    </label>
                  ))}
                </fieldset>
              </article>
            ))}
            <button
              type="button"
              onClick={saveReviewedQuestions}
              disabled={uploadBusy || !canSaveReviewedQuestions}
              className="rounded-lg bg-[#0F5257] px-4 py-3 text-xs font-semibold text-white disabled:opacity-60"
            >
              {uploadBusy ? "Saving…" : `Save ${paperReview.questions?.length || 0} reviewed questions`}
            </button>
            {!canSaveReviewedQuestions && (
              <p className="m-0 text-xs text-amber-800">Complete every question, all four options, and select its correct answer before saving.</p>
            )}
          </div>
        )}
      </div>

      <div id="assessment-question-bank" className="rounded-2xl border border-[#A3E4D7] bg-white p-5">
        <div className="flex flex-wrap items-center justify-between gap-2">
          <h3 className="m-0 text-base font-semibold text-[#0F5257]">Coverage by department</h3>
          <button onClick={onOpenBenchmarks} className="text-xs font-semibold text-[#208967]">Manage benchmarks →</button>
        </div>
        <div className="mt-4 grid gap-4 xl:grid-cols-2">
          {(overview?.departments || []).map((department) => (
            <article key={department.name} className="rounded-xl border border-slate-100 p-4">
              <div className="flex items-center justify-between gap-2">
                <strong className="text-sm text-[#123d30]">{department.name}</strong>
                <span className="text-[11px] text-slate-500">{department.employeeCount} employee{department.employeeCount === 1 ? "" : "s"}</span>
              </div>
              {department.benchmarks.length === 0 ? (
                <p className="mb-0 mt-3 rounded-lg bg-[#E8F8F5] px-3 py-2 text-xs text-slate-600">
                  No benchmarks yet, so employees here have no assessment. Set the subjects and targets in Department Benchmarks.
                </p>
              ) : (
                <table className="mt-3 w-full border-collapse text-left text-xs">
                  <thead><tr className="border-b border-slate-100 text-[10px] uppercase tracking-wide text-slate-400"><th className="py-2">Subject</th><th className="py-2">Target</th><th className="py-2">Questions</th><th className="py-2">Status</th><th className="py-2" /></tr></thead>
                  <tbody>
                    {department.benchmarks.map((row) => (
                      <tr key={row.benchmarkId} className="border-b border-slate-50">
                        <td className="py-2 font-semibold">{row.competency}</td>
                        <td className="py-2">{row.targetPercent}%</td>
                        <td className="py-2">{row.questionCount}</td>
                        <td className="py-2"><StatusBadge status={row.status} /></td>
                        <td className="py-2 text-right"><button onClick={() => { setFilter(row.competency); setForm({ ...emptyForm, competency: row.competency }); setEditingId(null); }} className="font-semibold text-[#208967]">Add question</button></td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              )}
            </article>
          ))}
        </div>
        {!(overview?.departments || []).length && <p className="mt-4 rounded-xl bg-[#E8F8F5] p-5 text-sm text-slate-500">Create a department in the Departments section, or load the starter pack to begin.</p>}
      </div>

      <div className="rounded-2xl border border-[#A3E4D7] bg-white p-5">
        <h3 className="m-0 text-base font-semibold text-[#0F5257]">{editingId ? "Edit question" : "Add a question"}</h3>
        <p className="mt-1 text-xs text-slate-500">Pick an existing subject or type a new one to create it. Each question has four options and exactly one correct answer.</p>
        <form onSubmit={saveQuestion} className="mt-4 space-y-3 rounded-xl bg-[#f4fbf8] p-4">
          <div className="grid gap-3 md:grid-cols-[2fr_1fr]">
            <label className="text-xs font-semibold text-slate-600">Subject (competency)
              <input required list="assessment-subjects" value={form.competency} onChange={(event) => setForm((current) => ({ ...current, competency: event.target.value }))} placeholder="Java" className={`${inputClass} h-10`} />
              <datalist id="assessment-subjects">{subjects.map((subject) => <option key={subject.name} value={subject.name} />)}</datalist>
            </label>
            <label className="text-xs font-semibold text-slate-600">Category {knownSubject ? <span className="font-normal text-slate-400">(existing subject)</span> : <span className="font-normal text-slate-400">(new subject)</span>}
              <select disabled={Boolean(knownSubject)} value={knownSubject ? knownSubject.category : form.category} onChange={(event) => setForm((current) => ({ ...current, category: event.target.value }))} className={`${inputClass} h-10 disabled:bg-slate-50`}>
                {[...new Set([knownSubject?.category, ...CATEGORIES].filter(Boolean))].map((category) => <option key={category}>{category}</option>)}
              </select>
            </label>
          </div>
          <label className="block text-xs font-semibold text-slate-600">Question
            <textarea required rows={2} maxLength={1000} value={form.questionText} onChange={(event) => setForm((current) => ({ ...current, questionText: event.target.value }))} className={`${inputClass} py-2`} />
          </label>
          <fieldset className="grid gap-2 md:grid-cols-2">
            <legend className="mb-1 text-xs font-semibold text-slate-600">Answer options — select the correct one</legend>
            {form.options.map((option, position) => (
              <label key={position} className="flex items-center gap-2 rounded-lg border border-slate-200 bg-white px-3 py-2 text-xs">
                <input type="radio" name="correct-option" checked={form.correctIndex === position} onChange={() => setForm((current) => ({ ...current, correctIndex: position }))} aria-label={`Option ${LETTERS[position]} is correct`} />
                <span className="font-semibold text-slate-500">{LETTERS[position]}</span>
                <input required maxLength={400} value={option} onChange={(event) => setOption(position, event.target.value)} placeholder={`Option ${LETTERS[position]}`} className="min-w-0 flex-1 bg-transparent outline-none" />
              </label>
            ))}
          </fieldset>
          <div className="flex gap-2">
            <button disabled={busy} className="rounded-lg bg-[#0F5257] px-4 py-3 text-xs font-semibold text-white disabled:opacity-60">{busy ? "Saving…" : editingId ? "Update question" : "Add question"}</button>
            {editingId && <button type="button" onClick={() => resetForm(false)} className="rounded-lg bg-slate-100 px-4 py-3 text-xs font-semibold text-slate-600">Cancel</button>}
          </div>
        </form>
      </div>

      <div className="rounded-2xl border border-[#A3E4D7] bg-white p-5">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <h3 className="m-0 text-base font-semibold text-[#0F5257]">Question bank <span className="text-xs font-normal text-slate-400">({visibleQuestions.length} shown)</span></h3>
          <label className="text-xs font-semibold text-slate-600">Subject
            <select value={filter} onChange={(event) => setFilter(event.target.value)} className="ml-2 h-9 rounded-lg border border-slate-200 bg-white px-2 text-xs font-normal">
              <option value="">All subjects</option>
              {subjects.map((subject) => <option key={subject.name} value={subject.name}>{subject.name} ({subject.questionCount})</option>)}
            </select>
          </label>
        </div>
        {filter && (() => {
          const subject = subjects.find((item) => item.name.toLowerCase() === filter.toLowerCase());
          return subject ? <p className="mb-0 mt-3 text-xs text-slate-500">Used by: {subject.usedBy.length ? subject.usedBy.join(", ") : "no department benchmark yet"} · <StatusBadge status={subject.status} /></p> : null;
        })()}
        <ul className="m-0 mt-4 list-none space-y-3 p-0">
          {visibleQuestions.map((question) => (
            <li key={question.id} className="rounded-xl border border-slate-100 p-4">
              <div className="flex flex-wrap items-start justify-between gap-2">
                <div className="min-w-0 flex-1">
                  <span className="rounded-full bg-[#E8F8F5] px-2 py-1 text-[10px] font-semibold text-[#0F5257]">{question.competency}</span>
                  <p className="mb-0 mt-2 text-sm font-medium text-[#123d30]">{question.questionText}</p>
                </div>
                <div className="flex gap-3 text-xs">
                  <button onClick={() => startEdit(question)} className="font-semibold text-[#208967]">Edit</button>
                  <button onClick={() => removeQuestion(question)} className="font-semibold text-rose-700">Delete</button>
                </div>
              </div>
              <ol className="m-0 mt-2 grid list-none gap-1 p-0 text-xs text-slate-600 sm:grid-cols-2">
                {question.options.map((option, position) => (
                  <li key={position} className={position === question.correctIndex ? "font-semibold text-emerald-700" : ""}>{LETTERS[position]}. {option}{position === question.correctIndex ? " ✓" : ""}</li>
                ))}
              </ol>
            </li>
          ))}
        </ul>
        {!visibleQuestions.length && <p className="mt-4 rounded-xl bg-[#E8F8F5] p-5 text-sm text-slate-500">No questions here yet. Add the first one above.</p>}
      </div>
    </section>
  );
}
