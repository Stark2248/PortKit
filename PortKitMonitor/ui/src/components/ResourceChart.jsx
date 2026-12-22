import React, { useMemo, useState } from 'react'
import { labels, format } from '../metrics.js'

const clock = time => new Date(time).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit' })

export default function ResourceChart({ metric, points, minutes, limits }) {
  const [cursor, setCursor] = useState(null)
  const chart = useMemo(() => {
    const end = points.at(-1)?.time || Date.now()
    const start = end - minutes * 60000
    const x = time => Math.round(600 * (time - start) / (end - start))
    const peak = points.reduce((n,p) => Math.max(n, p[metric] ?? 0), 0)
    const max = Math.max(peak, limits?.warning || 0, limits?.critical || 0, 0.001) * 1.1
    const y = value => Math.round(92 - 86 * value / max)
    let path = '', last = null, prev = null
    for (const p of points) {
      if (p[metric] == null) { prev = null; continue }
      path += (prev && p.time - prev.time < 25000 ? 'L' : 'M') + x(p.time) + ' ' + y(p[metric])
      prev = last = p
    }
    return { start, end, x, y, path, peak, last }
  }, [metric, points, minutes, limits])
  const { start, end, x, y, path, peak, last } = chart
  const time = cursor == null ? end : start + cursor * (end - start)
  const p = cursor == null ? points.at(-1) : points.reduce((best, v) =>
    Math.abs(v.time-time) < Math.abs(best.time-time) ? v : best, points[0])
  const sample = p && Math.abs(p.time-time) <= Math.max(10000, minutes*100) ? p : null
  return (
    <div className={'resource-chart ' + metric}>
      <div className="line"><strong>{labels[metric]} · {format(metric, sample?.[metric])}</strong>
        <small>{cursor == null ? 'Peak ' + format(metric, last ? peak : null) : clock(time)}</small></div>
      {!last ? <p>{metric === 'disk' ? 'Waiting for Docker storage data' : 'No readings in this range'}</p> :
        <svg viewBox="0 0 600 100" preserveAspectRatio="none" role="img" aria-label={labels[metric] + ' over ' + minutes + ' minutes'}
          onPointerLeave={() => setCursor(null)} onPointerMove={(event) => {
            const box = event.currentTarget.getBoundingClientRect()
            setCursor((event.clientX - box.left) / box.width)
          }}>
          {[8, 50, 92].map(n => <path key={n} d={'M0 ' + n + 'H600'} stroke="#e3e8f1" />)}
          {['warning','critical'].map(level => limits?.[level] &&
            <path key={level} d={'M0 ' + y(limits[level]) + 'H600'} stroke={level === 'warning' ? '#bd7700' : '#cd384e'} strokeDasharray="6 4">
              <title>{level + ' · ' + format(metric, limits[level])}</title>
            </path>)}
          <path d={path} fill="none" stroke="currentColor" strokeWidth="2.5" />
          {cursor != null && <path d={'M' + x(time) + ' 0v100'} stroke="#8994ab" />}
          {sample?.[metric] != null && <circle cx={x(sample.time)} cy={y(sample[metric])} r="4" fill="currentColor" />}
        </svg>}
      <div className="line"><small>{clock(start)}</small><small>{clock(end)}</small></div>
    </div>
  )
}
