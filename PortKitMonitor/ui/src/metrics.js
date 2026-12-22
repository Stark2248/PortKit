export const labels = { cpu: 'CPU', memory: 'Memory', disk: 'Disk' }
export function format(metric, n) {
  if (n == null) return '—'
  if (metric === 'cpu') return +n.toFixed(2) + '%'
  if (n >= 1024) return +(n / 1024).toFixed(2) + ' GiB'
  if (n > 0 && n < 1) return Math.max(1, Math.round(n * 1024)) + ' KiB'
  return +n.toFixed(2) + ' MiB'
}
export function describe(event) {
  const { label, metric, value, threshold, level } = event
  return label + ' · ' + labels[metric] + ' ' + level +
    (value == null ? '' : ' · ' + format(metric, value) + ' / ' + format(metric, threshold))
}
export const eventKey = (e) => [e.time, e.id, e.metric, e.level].join('-')
