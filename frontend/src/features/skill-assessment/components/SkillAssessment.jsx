import { useEffect, useState } from 'react'
import '../styles/skillAssessment.css'
import { request } from '../../../shared/services/api'
import {
  clearResult, growth, levelFor, loadDone, loadResult, percentOf, recommendations,
  saveResult, toggleDone,
} from '../data/skillAssessmentData'

const LETTERS = ['A', 'B', 'C', 'D']

const Icon = ({ children, size = 16 }) => (
  <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor"
    strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">
    {children}
  </svg>
)
const ArrowLeft = () => <Icon><path d="M19 12H5" /><path d="m12 19-7-7 7-7" /></Icon>
const ArrowRight = () => <Icon><path d="M5 12h14" /><path d="m12 5 7 7-7 7" /></Icon>
const Check = () => <Icon><path d="M20 6 9 17l-5-5" /></Icon>
const Clock = () => <Icon size={13}><circle cx="12" cy="12" r="10" /><path d="M12 6v6l4 2" /></Icon>
const Book = () => (
  <Icon size={13}>
    <path d="M2 3h6a4 4 0 0 1 4 4v14a3 3 0 0 0-3-3H2z" />
    <path d="M22 3h-6a4 4 0 0 0-4 4v14a3 3 0 0 1 3-3h7z" />
  </Icon>
)
const External = () => (
  <Icon size={14}>
    <path d="M15 3h6v6" /><path d="M10 14 21 3" />
    <path d="M18 13v6a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h6" />
  </Icon>
)
const Retake = () => (
  <Icon size={15}>
    <path d="M3 12a9 9 0 1 0 9-9 9.75 9.75 0 0 0-6.74 2.74L3 8" /><path d="M3 3v5h5" />
  </Icon>
)

const messageOf = (error) =>
  error instanceof Error ? error.message.replace(/^HTTP \d+: /, '') : 'The request failed.'

/**
 * Skills and assessment page driven by the central assessment system.
 * The server builds the paper from HR's department benchmarks and grades the answers.
 * Optional props: onComplete({ scores, attempt }) is called after a submission is saved; onRetake() on retake.
 */
export default function SkillAssessment({ onComplete, onRetake, persistedResult }) {
  const [localSaved, setLocalSaved] = useState(loadResult)
  const saved = persistedResult?.scores?.length ? persistedResult : localSaved
  const [paper, setPaper] = useState(null)
  const [loadingPaper, setLoadingPaper] = useState(false)
  const [loadError, setLoadError] = useState('')
  const [reloadKey, setReloadKey] = useState(0)
  const [index, setIndex] = useState(0)
  const [answers, setAnswers] = useState({})
  const [done, setDone] = useState(loadDone)
  const [submitting, setSubmitting] = useState(false)
  const [submitError, setSubmitError] = useState('')

  // Fetch a fresh paper whenever there is no saved result to show (first visit, or after a retake).
  useEffect(() => {
    if (saved) return undefined
    let cancelled = false
    setLoadingPaper(true)
    setLoadError('')
    request('/employee/assessment/paper')
      .then((data) => {
        if (cancelled) return
        setPaper(data)
        setAnswers({})
        setIndex(0)
      })
      .catch((error) => { if (!cancelled) setLoadError(messageOf(error)) })
      .finally(() => { if (!cancelled) setLoadingPaper(false) })
    return () => { cancelled = true }
  }, [saved, reloadKey])

  const questions = paper?.questions || []
  const total = questions.length
  const answered = Object.keys(answers).length

  const submit = async () => {
    if (submitting) return
    setSubmitting(true)
    setSubmitError('')
    try {
      const byId = {}
      questions.forEach((question, i) => { byId[question.id] = answers[i] })
      const result = await request('/employee/assessment/submit', {
        method: 'POST',
        body: JSON.stringify({ answers: byId }),
      })
      saveResult(result.scores, result.submittedAt)
      setLocalSaved(loadResult())
      await onComplete?.({ scores: result.scores, attempt: { submittedAt: result.submittedAt } })
    } catch (error) {
      setSubmitError(messageOf(error) || 'The assessment could not be saved. Please try again.')
    } finally {
      setSubmitting(false)
    }
  }

  // A retake asks a fresh random mix of questions from the bank.
  const retake = () => {
    clearResult()
    setLocalSaved(null)
    setPaper(null)
    setAnswers({})
    setIndex(0)
    setSubmitError('')
    setReloadKey((key) => key + 1)
    onRetake?.()
  }

  if (saved) {
    return (
      <div className="sa-root">
        <Results saved={saved} done={done} setDone={setDone} onRetake={retake} />
      </div>
    )
  }

  if (loadingPaper || (!paper && !loadError)) {
    return <div className="sa-root"><div className="sa-wrap"><div className="sa-card sa-muted">Preparing your assessment…</div></div></div>
  }

  if (loadError) {
    return (
      <div className="sa-root"><div className="sa-wrap"><div className="sa-card">
        <p role="alert" style={{ margin: 0 }}>{loadError}</p>
        <button type="button" className="sa-btn" style={{ marginTop: 12 }} onClick={() => setReloadKey((key) => key + 1)}>Try again</button>
      </div></div></div>
    )
  }

  if (!paper.ready) {
    return (
      <div className="sa-root"><div className="sa-wrap"><div className="sa-card">
        <h2 className="sa-title">No assessment available yet</h2>
        <p className="sa-muted" style={{ margin: '6px 0 0' }}>{paper.message}</p>
        {paper.pending?.length > 0 && (
          <p className="sa-small sa-muted" style={{ margin: '10px 0 0' }}>
            Waiting for HR to add questions for: {paper.pending.join(', ')}.
          </p>
        )}
      </div></div></div>
    )
  }

  const q = questions[index]
  const isLast = index === total - 1

  return (
    <div className="sa-root">
      <div className="sa-wrap">
        <div className="sa-scope">
          <span className="sa-small sa-muted">
            {paper.department ? `${paper.department} assessment` : 'Your assessment'} · set by HR benchmarks
          </span>
          <div className="sa-chips">
            {paper.competencies.map((c) => (
              <span key={c.name} className="sa-chip-tag">{c.name} · target {c.targetPercent}%</span>
            ))}
          </div>
          {paper.pending?.length > 0 && (
            <span className="sa-small sa-faint">Not yet available (HR is adding questions): {paper.pending.join(', ')}</span>
          )}
        </div>
        <div className="sa-card">
          <div className="sa-between sa-small">
            <span className="sa-step">Question {index + 1} of {total}</span>
            <span className="sa-faint">{answered}/{total} answered</span>
          </div>
          <div className="sa-track">
            <div className="sa-fill" style={{ width: `${((index + 1) / total) * 100}%` }} />
          </div>

          <div className="sa-topic">{q.topic}</div>
          <h2 className="sa-question">{q.q}</h2>

          <div className="sa-options" role="radiogroup" aria-label="Answers">
            {q.options.map((opt, i) => {
              const selected = answers[index] === i
              return (
                <button
                  key={`${q.id}-${i}`}
                  type="button"
                  role="radio"
                  aria-checked={selected}
                  className={`sa-option${selected ? ' is-selected' : ''}`}
                  onClick={() => setAnswers({ ...answers, [index]: i })}
                >
                  <span className="sa-chip">{LETTERS[i]}</span>
                  <span>{opt}</span>
                </button>
              )
            })}
          </div>

          <div className="sa-nav">
            <button type="button" className="sa-btn plain" disabled={index === 0}
              onClick={() => setIndex(index - 1)}>
              <ArrowLeft /> Previous
            </button>

            <div className="sa-dots">
              {questions.map((_, i) => (
                <button
                  key={i}
                  type="button"
                  aria-label={`Question ${i + 1}`}
                  disabled={answers[i] === undefined && i !== index}
                  className={`sa-dot${i === index ? ' current' : answers[i] !== undefined ? ' answered' : ''}`}
                  onClick={() => setIndex(i)}
                />
              ))}
            </div>

            {isLast ? (
              <button type="button" className="sa-btn primary" disabled={answered < total || submitting} onClick={submit}>
                {submitting ? 'Saving assessment…' : 'Submit and get recommendations'}
              </button>
            ) : (
              <button type="button" className="sa-btn primary" disabled={answers[index] === undefined}
                onClick={() => setIndex(index + 1)}>
                Next <ArrowRight />
              </button>
            )}
          </div>
        </div>
        {submitError && <p className="sa-footer" role="alert">{submitError}</p>}
        <p className="sa-footer">
          Questions come from the central question bank for the subjects HR benchmarked for your department. Answers are graded on the server and saved to your employee record.
        </p>
      </div>
    </div>
  )
}
function CourseRow({ course, topic, done, onToggle }) {
  const finished = done.includes(course.title)
  return (
    <div className="sa-course">
      <div>
        <div className="sa-small">
          {topic && <span className="sa-topic" style={{ margin: 0 }}>{topic}</span>}
          <span className="sa-level">{course.level}</span>
        </div>
        <div className="sa-course-title">{course.title}</div>
        <div className="sa-meta">
          <span><Clock /> {course.hours} hours</span>
          <span><Book /> {course.source}</span>
        </div>
      </div>
      <div className="sa-actions">
        <a className="sa-btn" href={course.url} target="_blank" rel="noreferrer">
          Find course <External />
        </a>
        <button type="button" className={`sa-btn ${finished ? 'done' : 'primary'}`}
          onClick={() => onToggle(course.title)}>
          {finished ? (<><Check /> Completed</>) : 'Mark complete'}
        </button>
      </div>
    </div>
  )
}

function Results({ saved, done, setDone, onRetake }) {
  const scores = saved.scores || []
  const recs = recommendations(scores)
  const growing = growth(scores)
  const suggested = recs.flatMap((r) => r.courses)
  const finishedCount = suggested.filter((c) => done.includes(c.title)).length
  const toggle = (title) => setDone(toggleDone(title))

  return (
    <div className="sa-wrap sa-stack">
      <div className="sa-card">
        <h2 className="sa-title">Your scores by topic</h2>
        <div className="sa-scores">
          {scores.map((s) => {
            const ok = s.right >= s.target
            const percent = s.percent ?? percentOf(s.right, s.total)
            const targetPercent = s.targetPercent ?? percentOf(s.target, s.total)
            return (
              <div key={s.topic}>
                <div className="sa-score-top">
                  <span>{s.topic} <span className="sa-faint sa-small">{s.level || levelFor(percent)}</span></span>
                  <span style={{ fontWeight: 600, color: ok ? 'var(--sa-ok)' : '#b57a05' }}>
                    {s.right} of {s.total} ({percent}%) - target {targetPercent}%
                  </span>
                </div>
                <div className="sa-track" style={{ marginTop: 4 }}>
                  <div className={`sa-fill ${ok ? 'ok' : 'warn'}`}
                    style={{ width: `${(s.right / s.total) * 100}%` }} />
                </div>
              </div>
            )
          })}
        </div>
      </div>

      <div className="sa-banner">
        {recs.length === 0
          ? 'You meet the target level in every topic. See the courses below to keep growing.'
          : `Standard recommendations are shown based on your scores. ${finishedCount} of ${suggested.length} suggested courses completed.`}
      </div>

      {recs.map((r) => (
        <div key={r.topic} className="sa-card">
          <div className="sa-between">
            <span className="sa-topic" style={{ margin: 0 }}>{r.topic}</span>
            <span className={`sa-badge ${r.priority.toLowerCase()}`}>{r.priority} priority</span>
          </div>
          <p className="sa-small sa-muted" style={{ margin: '6px 0 4px' }}>
            You scored {r.right} of {r.total} in {r.topic}, which is below the benchmark HR set for your
            department. Work through these courses in order.
          </p>
          {r.courses.map((c) => (
            <CourseRow key={c.title} course={c} done={done} onToggle={toggle} />
          ))}
        </div>
      ))}

      {growing.length > 0 && (
        <div className="sa-card">
          <h2 className="sa-title">Keep growing</h2>
          <p className="sa-small sa-muted" style={{ margin: '6px 0 4px' }}>
            You met the target in these topics. Advanced courses can take you further.
          </p>
          {growing.map((g) => (
            <CourseRow key={g.course.title} course={g.course} topic={g.topic} done={done} onToggle={toggle} />
          ))}
        </div>
      )}

      <div className="sa-between" style={{ justifyContent: 'flex-start' }}>
        <button type="button" className="sa-btn" onClick={onRetake}><Retake /> Retake assessment</button>
        <span className="sa-small sa-muted">
          A retake asks a different mix of questions. Finish some courses first to see your progress.
        </span>
      </div>
    </div>
  )
}
