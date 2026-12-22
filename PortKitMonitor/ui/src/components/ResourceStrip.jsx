import React from 'react'
import { format, describe } from '../metrics.js'

export function ResourceStrip({ point, alerts = [], open, name }) {
  const level = alerts.some(e => e.level === 'critical') ? 'critical' : alerts.length ? 'warning' : ''
  return (
    <button className={'resource-strip ' + level} onClick={open} aria-label={'Metrics and alerts for ' + name}>
      <span>CPU <b>{format('cpu', point?.cpu)}</b></span>
      <span>Memory <b>{format('memory', point?.memory)}</b></span>
      <span>Disk <b>{format('disk', point?.disk)}</b></span>
      <strong>{level && level + ' · '}Metrics ↗</strong>
    </button>
  )
}

export function ResourceSummary({ data, open }) {
  const point = data?.current?.all
  const budget = data?.settings?.all?.limits.memory?.critical
  const active = data?.active || []
  return (
    <div className="resource-summary">
      <button onClick={open} className="resource-total">
        <span>CPU <b>{format('cpu', point?.cpu)}</b></span>
        <span>Memory <b>{format('memory', point?.memory)}
          {budget && ' / ' + format('memory', budget)}</b>
          {budget && point?.memory != null && <progress aria-label="Memory budget" max={budget} value={point.memory} />}
        </span>
        <span>Disk <b>{format('disk', point?.disk)}</b></span>
        <strong>{active.length ? active.length + (active.length === 1 ? ' active alert · ' : ' active alerts · ') : ''}Metrics &amp; budget ↗</strong>
      </button>
      {data?.error && <p role="alert">{data.error}</p>}
      <div aria-live="polite">
        {active.map(e => <button className={'resource-alert ' + e.level} key={e.id+e.metric} onClick={open}>
          {describe(e)} · triggered {new Date(e.time).toLocaleTimeString()}
        </button>)}
      </div>
    </div>
  )
}
