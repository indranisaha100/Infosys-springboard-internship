import { useCallback, useEffect, useState } from "react";
import { request } from "../../../shared/services/api";

const inputClass = "mt-2 h-10 w-full rounded-lg border border-slate-200 bg-white px-3 text-xs font-normal outline-none focus:border-[#50C878]";
const QUESTION_STATUS = {
  READY: { label: "Ready", className: "bg-emerald-50 text-emerald-700" },
  NEEDS_MORE: { label: "Few questions", className: "bg-amber-50 text-amber-700" },
  NO_QUESTIONS: { label: "No questions", className: "bg-rose-50 text-rose-700" },
};
const emptyForm = { roleName: "", competency: "", requiredProficiency: "Intermediate" };

function message(error) {
  return error instanceof Error ? error.message.replace(/^HTTP \d+: /, "") : "The request failed.";
}

export default function HrRoleBenchmarks({ onChanged, onOpenAssessment }) {
  const [rows, setRows] = useState([]);
  const [options, setOptions] = useState({ departments: [], competencies: [], competencyDetails: [], proficiencies: [] });
  const [form, setForm] = useState(emptyForm);
  const [editingId, setEditingId] = useState(null);
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");

  const load = useCallback(async () => {
    try {
      const [impact, choices] = await Promise.all([
        request("/hr/role-requirements/impact"),
        request("/hr/role-requirements/options"),
      ]);
      setRows(impact || []);
      setOptions(choices || { departments: [], competencies: [], competencyDetails: [], proficiencies: [] });
      setError("");
    } catch (loadError) {
      setError(message(loadError));
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  async function submit(event) {
    event.preventDefault();
    setSaving(true);
    setError("");
    setSuccess("");
    try {
      await request(editingId ? `/hr/role-requirements/${editingId}` : "/hr/role-requirements", {
        method: editingId ? "PUT" : "POST",
        body: JSON.stringify({
          roleName: form.roleName.trim(),
          competency: form.competency.trim(),
          requiredProficiency: form.requiredProficiency.trim(),
        }),
      });
      setForm(emptyForm);
      setEditingId(null);
      setSuccess("Department benchmark saved and applied to the HR dashboard gap analysis.");
      await load();
      onChanged?.();
    } catch (saveError) {
      setError(message(saveError));
    } finally {
      setSaving(false);
    }
  }

  async function remove(row) {
    if (!window.confirm(`Delete the ${row.competency} benchmark for ${row.roleName}?`)) return;
    setError("");
    setSuccess("");
    try {
      await request(`/hr/role-requirements/${row.id}`, { method: "DELETE" });
      if (editingId === row.id) { setEditingId(null); setForm(emptyForm); }
      setSuccess("Department benchmark deleted.");
      await load();
      onChanged?.();
    } catch (deleteError) {
      setError(message(deleteError));
    }
  }

  function edit(row) {
    setEditingId(row.id);
    setForm({ roleName: row.roleName, competency: row.competency, requiredProficiency: row.requiredProficiency });
    setSuccess("");
    window.scrollTo({ top: 0, behavior: "smooth" });
  }

  const selectedDetail = (options.competencyDetails || []).find((detail) => detail.name.toLowerCase() === form.competency.trim().toLowerCase());

  if (loading) return <p className="rounded-xl border border-[#A3E4D7] bg-white p-6 text-sm text-slate-500">Loading department benchmarks…</p>;

  return (
    <section className="rounded-2xl border border-[#A3E4D7] bg-white p-5">
      <div className="mb-5">
        <h2 className="m-0 text-lg font-semibold text-[#0F5257]">Department benchmarks</h2>
        <p className="mt-1 text-xs text-slate-500">
          Set each department's subject and target score. Employees are assessed only on their department's subjects, using the shared question bank. Employees not yet assessed in a benchmarked subject count as a full gap in the HR analysis.
        </p>
      </div>
      {error && <p role="alert" className="mb-3 rounded-lg bg-rose-50 px-3 py-2 text-xs text-rose-700">{error}</p>}
      {success && <p role="status" className="mb-3 rounded-lg bg-[#E8F8F5] px-3 py-2 text-xs text-[#0F5257]">{success}</p>}

      <form onSubmit={submit} className="grid gap-3 rounded-xl bg-[#f4fbf8] p-4 md:grid-cols-[1fr_1fr_1fr_auto]">
        <label className="text-xs font-semibold text-slate-600">Department
          <select required value={form.roleName} onChange={(event) => setForm((current) => ({ ...current, roleName: event.target.value }))} className={inputClass}>
            <option value="">Select a department</option>
            {options.departments.map((department) => <option key={department} value={department}>{department}</option>)}
          </select>
        </label>
        <label className="text-xs font-semibold text-slate-600">Subject
          <input required list="benchmark-competencies" value={form.competency} onChange={(event) => setForm((current) => ({ ...current, competency: event.target.value }))} placeholder="Java" className={inputClass} />
          <datalist id="benchmark-competencies">{options.competencies.map((competency) => <option key={competency} value={competency} />)}</datalist>
          {selectedDetail && (
            <span className="mt-1 block text-[11px] font-normal text-amber-700">
              {selectedDetail.status === "READY"
                ? `${selectedDetail.questionCount} questions available for this subject.`
                : selectedDetail.questionCount === 0
                  ? "No questions exist for this subject yet."
                  : `Only ${selectedDetail.questionCount} question${selectedDetail.questionCount === 1 ? "" : "s"} for this subject.`}
            </span>
          )}
          {form.competency.trim() && !selectedDetail && (
            <span className="mt-1 block text-[11px] font-normal text-amber-700">Save this department benchmark first; then upload a paper for the subject from the benchmark list.</span>
          )}
        </label>
        <label className="text-xs font-semibold text-slate-600">Target proficiency
          <input required list="benchmark-levels" value={form.requiredProficiency} onChange={(event) => setForm((current) => ({ ...current, requiredProficiency: event.target.value }))} placeholder="Advanced or 85%" className={inputClass} />
          <datalist id="benchmark-levels">{options.proficiencies.map((level) => <option key={level} value={level} />)}</datalist>
        </label>
        <div className="flex items-end gap-2">
          <button disabled={saving || options.departments.length === 0} className="rounded-lg bg-[#0F5257] px-4 py-3 text-xs font-semibold text-white disabled:opacity-60">{saving ? "Saving…" : editingId ? "Update" : "Add department benchmark"}</button>
          {editingId && <button type="button" onClick={() => { setEditingId(null); setForm(emptyForm); }} className="rounded-lg bg-slate-100 px-4 py-3 text-xs font-semibold text-slate-600">Cancel</button>}
        </div>
      </form>
      {!options.departments.length && <p className="mb-0 mt-2 text-[11px] text-amber-700">Create a department before adding a department benchmark.</p>}
      <p className="mb-0 mt-2 text-[11px] text-slate-500">Levels: Beginner = 50%, Intermediate = 70%, Advanced = 90%, Expert = 95%, or any percentage from 1 to 100.</p>

      <div className="mt-5 overflow-x-auto">
        <table className="w-full min-w-[860px] border-collapse text-left text-xs">
          <thead>
            <tr className="border-b border-slate-100 text-[10px] uppercase tracking-wide text-slate-400">
              <th className="py-3">Department</th><th className="py-3">Subject</th><th className="py-3">Target</th>
              <th className="py-3">Questions</th><th className="py-3">Employees covered</th><th className="py-3">Assessed</th><th className="py-3">Average score</th><th className="py-3">Below target</th><th className="py-3" />
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.id} className="border-b border-slate-50">
                <td className="py-3 font-semibold">{row.roleName}</td>
                <td className="py-3">{row.competency}</td>
                <td className="py-3">{row.requiredProficiency} <span className="text-slate-400">({row.targetPercent}%)</span></td>
                <td className="py-3">
                  {(() => {
                    const status = QUESTION_STATUS[row.questionStatus] || QUESTION_STATUS.NO_QUESTIONS;
                    return <span className={`rounded-full px-2 py-1 text-[10px] font-semibold ${status.className}`} title={`${row.questionCount} question${row.questionCount === 1 ? "" : "s"} in the bank`}>{row.questionCount ?? 0} · {status.label}</span>;
                  })()}
                </td>
                <td className="py-3">
                  {row.employeesCovered === 0
                    ? <span className="rounded-full bg-amber-50 px-2 py-1 text-[10px] font-semibold text-amber-700" title="No employee in this department">No employees</span>
                    : row.employeesCovered}
                </td>
                <td className="py-3">{row.assessed}/{row.employeesCovered}</td>
                <td className="py-3">{row.averageScore == null ? "—" : `${row.averageScore}%`}</td>
                <td className="py-3">{row.employeesCovered ? <strong className={row.belowTarget ? "text-rose-700" : "text-emerald-700"}>{row.belowTarget}</strong> : "—"}</td>
                <td className="py-3 text-right">
                  <button onClick={() => onOpenAssessment?.({ department: row.roleName, subject: row.competency })} className="mr-3 font-semibold text-[#208967]">Upload paper</button>
                  <button onClick={() => edit(row)} className="mr-3 font-semibold text-[#208967]">Edit</button>
                  <button onClick={() => remove(row)} className="font-semibold text-rose-700">Delete</button>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      {!rows.length && <p className="mt-4 rounded-xl bg-[#E8F8F5] p-5 text-sm text-slate-500">No department benchmarks have been configured yet.</p>}
    </section>
  );
}
