const errors = /\b(error|err|fatal|exception|panic|failed|failure|critical|severe)\b|\w+Exception\b/i
const warnings = /\b(warn|warning|warnings)\b/i
export function logEntry(raw, key) {
  const split = raw.indexOf(' ')
  const time = raw.slice(0, split)
  const message = raw.slice(split + 1)
  const level = errors.test(message) ? 'error' : warnings.test(message) ? 'warning' : 'other'
  return { raw, time, message, level, key }
}

export function filterLogs(entries, query, level) {
  const text = query.trim().toLowerCase()
  return entries.filter((entry) =>
    (level === 'all' || entry.level === level) && (!text || entry.raw.toLowerCase().includes(text)),
  )
}

export function appendLogs(entries, lines, start) {
  const added = lines.map((line, index) => logEntry(line, start + index))
  return entries.concat(added).slice(-2000)
}
