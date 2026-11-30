export const RESULT_KEY = 'kgip_skill_assessment_result'
export const DONE_KEY = 'kgip_completed_courses'

// Questions, subjects and targets are no longer defined here. HR sets them in the dashboard (departments,
// department benchmarks and the question bank); the server builds each employee's paper and grades it.

// Curated catalog for common topics, 4 courses per topic in learning order:
// Beginner, Beginner, Intermediate, Advanced. Topics HR adds that are not listed here use `coursesFor` below.
export const COURSES = {
  Java: [
    { level: 'Beginner', title: 'Java Basics and Object-Oriented Programming', hours: 6, source: 'Oracle Java Tutorials', url: 'https://docs.oracle.com/javase/tutorial/' },
    { level: 'Beginner', title: 'Java Syntax, Variables and Control Flow', hours: 4, source: 'Oracle Java Tutorials', url: 'https://docs.oracle.com/javase/tutorial/' },
    { level: 'Intermediate', title: 'Java Programming Fundamentals and Collections', hours: 4, source: 'Oracle Java Tutorials', url: 'https://docs.oracle.com/javase/tutorial/' },
    { level: 'Advanced', title: 'Java Streams, Concurrency and Performance', hours: 6, source: 'Oracle Java Tutorials', url: 'https://docs.oracle.com/javase/tutorial/' },
  ],
  SQL: [
    { level: 'Beginner', title: 'SQL Essentials: SELECT, WHERE and JOIN', hours: 4, source: 'W3Schools', url: 'https://www.w3schools.com/sql/' },
    { level: 'Beginner', title: 'Creating and Changing Tables in SQL', hours: 3, source: 'W3Schools', url: 'https://www.w3schools.com/sql/' },
    { level: 'Intermediate', title: 'SQL Grouping, Joins and Subqueries', hours: 5, source: 'W3Schools', url: 'https://www.w3schools.com/sql/' },
    { level: 'Advanced', title: 'SQL Query Optimization and Indexing', hours: 5, source: 'Use The Index, Luke', url: 'https://use-the-index-luke.com/' },
  ],
  React: [
    { level: 'Beginner', title: 'React Basics: Components, JSX and Props', hours: 5, source: 'React docs', url: 'https://react.dev/learn' },
    { level: 'Beginner', title: 'State and Events in React', hours: 4, source: 'React docs', url: 'https://react.dev/learn' },
    { level: 'Intermediate', title: 'React Hooks and Side Effects', hours: 5, source: 'React docs', url: 'https://react.dev/learn' },
    { level: 'Advanced', title: 'Advanced React: Context, Performance and Patterns', hours: 6, source: 'React docs', url: 'https://react.dev/reference/react' },
  ],
  'Problem Solving': [
    { level: 'Beginner', title: 'Problem Solving Basics for Developers', hours: 3, source: 'GeeksforGeeks', url: 'https://www.geeksforgeeks.org/learn-data-structures-and-algorithms-dsa-tutorial/' },
    { level: 'Beginner', title: 'Arrays, Strings and Simple Algorithms', hours: 4, source: 'GeeksforGeeks', url: 'https://www.geeksforgeeks.org/learn-data-structures-and-algorithms-dsa-tutorial/' },
    { level: 'Intermediate', title: 'Structured Problem Solving for Developers', hours: 2, source: 'GeeksforGeeks', url: 'https://www.geeksforgeeks.org/learn-data-structures-and-algorithms-dsa-tutorial/' },
    { level: 'Advanced', title: 'Data Structures and Algorithms in Depth', hours: 10, source: 'GeeksforGeeks', url: 'https://www.geeksforgeeks.org/learn-data-structures-and-algorithms-dsa-tutorial/' },
  ],
  'REST APIs': [
    { level: 'Beginner', title: 'REST API Basics', hours: 2, source: 'restfulapi.net', url: 'https://restfulapi.net/' },
    { level: 'Beginner', title: 'HTTP Methods and Status Codes', hours: 2, source: 'MDN Web Docs', url: 'https://developer.mozilla.org/en-US/docs/Web/HTTP' },
    { level: 'Intermediate', title: 'Designing REST APIs', hours: 3, source: 'restfulapi.net', url: 'https://restfulapi.net/' },
    { level: 'Advanced', title: 'API Security and Versioning', hours: 4, source: 'restfulapi.net', url: 'https://restfulapi.net/' },
  ],
  'Git and Version Control': [
    { level: 'Beginner', title: 'Git Basics', hours: 2, source: 'Pro Git book', url: 'https://git-scm.com/book/en/v2' },
    { level: 'Beginner', title: 'Working with Remote Repositories', hours: 2, source: 'Pro Git book', url: 'https://git-scm.com/book/en/v2' },
    { level: 'Intermediate', title: 'Branching and Merging with Git', hours: 3, source: 'Pro Git book', url: 'https://git-scm.com/book/en/v2' },
    { level: 'Advanced', title: 'Advanced Git: Rebase, Stash and Team Workflows', hours: 4, source: 'Pro Git book', url: 'https://git-scm.com/book/en/v2' },
  ],
}

// Courses for any topic. Unlisted topics (new HR subjects) get a search-based learning path so the page never breaks.
export function coursesFor(topic) {
  if (COURSES[topic]) return COURSES[topic]
  const url = `https://www.google.com/search?q=${encodeURIComponent(`${topic} course for beginners`)}`
  const source = 'Web search'
  return [
    { level: 'Beginner', title: `${topic}: introduction and key concepts`, hours: 3, source, url },
    { level: 'Beginner', title: `${topic}: core terms and everyday practice`, hours: 3, source, url },
    { level: 'Intermediate', title: `${topic}: applying the skill at work`, hours: 4, source, url },
    { level: 'Advanced', title: `${topic}: advanced techniques and case studies`, hours: 5, source, url },
  ]
}

// Score bands used across the product: Beginner 50, Intermediate 70, Advanced 90, Expert 95.
export function levelFor(percent) {
  if (percent >= 95) return 'Expert'
  if (percent >= 90) return 'Advanced'
  if (percent >= 70) return 'Intermediate'
  if (percent >= 50) return 'Beginner'
  return 'Novice'
}

export const percentOf = (right, total) => (total > 0 ? Math.round((right / total) * 100) : 0)

function read(key, fallback) {
  try {
    return JSON.parse(localStorage.getItem(key)) ?? fallback
  } catch {
    return fallback
  }
}

// Latest saved attempt: { scores, submittedAt }, or null. Results saved by older versions
// (a fixed question list graded in the browser) are ignored.
export function loadResult() {
  const r = read(RESULT_KEY, null)
  const valid = r && Array.isArray(r.scores) && r.scores.length > 0
  return valid ? r : null
}

export const saveResult = (scores, submittedAt = new Date().toISOString()) =>
  localStorage.setItem(RESULT_KEY, JSON.stringify({ scores, submittedAt }))

export const clearResult = () => localStorage.removeItem(RESULT_KEY)

export const loadDone = () => read(DONE_KEY, [])
export function toggleDone(title) {
  const done = loadDone()
  const next = done.includes(title) ? done.filter((t) => t !== title) : [...done, title]
  localStorage.setItem(DONE_KEY, JSON.stringify(next))
  return next
}

// Topics below target, most urgent first, each with a path of courses.
// A score of 0 starts at Beginner (3 courses). A score of 1 continues with
// Intermediate and Advanced (2 courses).
export function recommendations(scores) {
  return scores
    .filter((s) => s.right < s.target)
    .map((s) => ({
      ...s,
      priority: s.right === 0 ? 'High' : 'Medium',
      courses: s.right === 0 ? coursesFor(s.topic).slice(0, 3) : coursesFor(s.topic).slice(2, 4),
    }))
    .sort((a, b) => (a.priority === b.priority ? 0 : a.priority === 'High' ? -1 : 1))
}

// Topics that met the target get an advanced course to keep growing.
export function growth(scores) {
  return scores
    .filter((s) => s.right >= s.target)
    .map((s) => ({ topic: s.topic, course: coursesFor(s.topic)[3] }))
}