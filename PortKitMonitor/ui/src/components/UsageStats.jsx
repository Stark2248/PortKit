import React from 'react'
import { format } from '../metrics.js'

function duration(ms) {
  const seconds = Math.floor(ms / 1000)
  if (seconds < 60) return seconds + 's'
  const minutes = Math.floor(seconds / 60)
  return minutes < 60 ? minutes + 'm ' + seconds % 60 + 's' : Math.floor(minutes / 60) + 'h ' + minutes % 60 + 'm'
}

export default function UsageStats({ data }) {
  if (!data) return <p>Loading usage…</p>
  if (!data.samples) return <p>No samples in this period. Readings refresh about every 10 seconds.</p>
  const rows = [
    ['Running time', data.observedMs ? duration(data.runningMs) : 'Awaiting next sample'],
    ['Observed starts', data.starts],
    ['CPU · average / peak', format('cpu', data.averageCpu) + ' / ' + format('cpu', data.peakCpu)],
    ['Memory · average / peak', format('memory', data.averageMemory) + ' / ' + format('memory', data.peakMemory)],
    ['Peak disk', format('disk', data.peakDisk)],
    ['Last seen running', data.lastRunning == null ? 'Not observed' : new Date(data.lastRunning).toLocaleString()]
  ]
  return <>
    <dl className="usage-stats">
      {rows.map(([label, value]) => <div key={label}><dt>{label}</dt><dd>{value}</dd></div>)}
    </dl>
    <p>Observed for {duration(data.observedMs)} across {data.samples} samples in this period.
      History is saved locally. Time while Monitor was closed is excluded.
      Runtime is estimated. Starts count stopped-to-running changes. CPU and memory use available running samples only.</p>
  </>
}
