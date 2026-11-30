import { useEffect, useState } from "react";
import AuthLayout from "../../../shared/components/AuthLayout";
import PasswordInput from "../../../shared/components/PasswordInput";
import { request } from "../../../shared/services/api";

export default function RegisterPage() {
  const [form, setForm] = useState({
    name: "", email: "", password: "", confirmPassword: "",
    requestedRole: "ROLE_EMPLOYEE", department: "",
  });
  const [departments, setDepartments] = useState([]);
  const [departmentsLoading, setDepartmentsLoading] = useState(true);
  const [departmentError, setDepartmentError] = useState("");
  const [error, setError] = useState("");
  const [success, setSuccess] = useState("");
  const [loading, setLoading] = useState(false);
  const update = (event) => setForm({ ...form, [event.target.name]: event.target.value });
  const departmentRequired = ["ROLE_EMPLOYEE", "ROLE_DEPARTMENT_HEAD"].includes(form.requestedRole);

  useEffect(() => {
    request("/auth/departments")
      .then((result) => setDepartments(Array.isArray(result) ? result : []))
      .catch((requestError) => setDepartmentError(requestError.message))
      .finally(() => setDepartmentsLoading(false));
  }, []);

  function updateRole(event) {
    const requestedRole = event.target.value;
    setForm((current) => ({
      ...current,
      requestedRole,
      department: ["ROLE_EMPLOYEE", "ROLE_DEPARTMENT_HEAD"].includes(requestedRole)
        ? current.department
        : "",
    }));
  }

  async function submit(event) {
    event.preventDefault();
    setError(""); setSuccess("");
    if (form.password !== form.confirmPassword) {
      setError("Passwords do not match.");
      return;
    }
    if (departmentRequired && !departments.includes(form.department)) {
      setError("Select a department created by HR.");
      return;
    }
    setLoading(true);
    try {
      const [firstName, ...lastParts] = form.name.trim().split(/\s+/);
      const result = await request("/auth/register", {
        method: "POST",
        body: JSON.stringify({
          firstName, lastName: lastParts.join(" "), email: form.email,
          password: form.password, requestedRole: form.requestedRole,
          department: departmentRequired ? form.department : "",
        }),
      });
      setSuccess(result.message || "Registration received. Your request is pending HR approval.");
      setForm({ name: "", email: "", password: "", confirmPassword: "", requestedRole: "ROLE_EMPLOYEE", department: "" });
    } catch (requestError) {
      setError(requestError.message);
    } finally { setLoading(false); }
  }

  return (
    <AuthLayout mode="register" title="Request an account" description="HR will review your details before your account is activated.">
      <form className="auth-form" onSubmit={submit}>
        <label>Full name<input name="name" value={form.name} onChange={update} autoComplete="name" required /></label>
        <label>Official email<input type="email" name="email" value={form.email} onChange={update} autoComplete="email" required /></label>
        <label>Requested role
          <select name="requestedRole" value={form.requestedRole} onChange={updateRole} required>
            <option value="ROLE_EMPLOYEE">Employee</option>
            <option value="ROLE_MANAGER">Manager</option>
            <option value="ROLE_MENTOR">Mentor</option>
            <option value="ROLE_HR">HR Specialist</option>
            <option value="ROLE_DEPARTMENT_HEAD">Department Head</option>
          </select>
        </label>
        {departmentRequired && <label>Department
          <select name="department" value={form.department} onChange={update} required disabled={departmentsLoading || departments.length === 0}>
            <option value="">{departmentsLoading ? "Loading departments…" : "Select an HR-created department"}</option>
            {departments.map((department) => <option key={department} value={department}>{department}</option>)}
          </select>
        </label>}
        {departmentError && departmentRequired && <p className="feedback error" role="alert">Departments could not be loaded: {departmentError}</p>}
        {departmentRequired && !departmentsLoading && !departmentError && departments.length === 0 && <p className="feedback error" role="alert">No departments are available. Contact HR before requesting this role.</p>}
        <div className="auth-password-field">
          <label htmlFor="register-password">Password</label>
          <PasswordInput id="register-password" name="password" value={form.password} onChange={update} minLength="8" autoComplete="new-password" required />
        </div>
        <div className="auth-password-field">
          <label htmlFor="register-confirm-password">Confirm password</label>
          <PasswordInput id="register-confirm-password" name="confirmPassword" value={form.confirmPassword} onChange={update} minLength="8" autoComplete="new-password" required />
        </div>
        {error && <p className="feedback error" role="alert">{error}</p>}
        {success && <p className="feedback" role="status">{success}</p>}
        <button className="primary-button" type="submit" disabled={loading || (departmentRequired && (departmentsLoading || Boolean(departmentError) || departments.length === 0))}>{loading ? "Submitting..." : "Submit for HR review"}<span>→</span></button>
      </form>
    </AuthLayout>
  );
}
