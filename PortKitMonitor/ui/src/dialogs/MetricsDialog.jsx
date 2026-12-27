import React, { useState, useEffect } from 'react'
import Dialog from '../components/Dialog'
import Icon from '../components/Icon'
import ResourceChart from '../components/ResourceChart'
import AlertSettings from '../components/AlertSettings'
import { historyFor, usageFor } from '../api/monitor.js'
import UsageStats from '../components/UsageStats'
import { labels, describe, eventKey } from '../metrics.js'

function Charts({ id, point, limits, usage }) {
  const [minutes, setMinutes] = useState(usage ? 1440 : 15)
  const [points, setPoints] = useState(null)
  const [error, setError] = useState('')
  useEffect(() => {
    let canceled = false
    const load = usage ? usageFor : historyFor
    load(id, minutes).then(values => {
      if (!canceled) { setPoints(values); setError('') }
    }).catch(e => { if (!canceled) setError(e.message) })
    return () => { canceled = true }
  }, [id, minutes, point?.time, usage])
  return (
    <>
      <div className="line">
        <small>{point ? 'Sampled ' + new Date(point.time).toLocaleTimeString() : 'Awaiting readings'}</small>
        <select aria-label="Time range" value={minutes} onChange={e => { setPoints(null); setMinutes(+e.target.value) }}>
          <option value={5}>5 minutes</option><option value={15}>15 minutes</option>
          <option value={60}>1 hour</option><option value={1440}>24 hours</option>
          {usage && <><option value={10080}>7 days</option><option value={43200}>30 days</option></>}
        </select>
      </div>
      {error && <p role="alert">{error}</p>}
      {usage ? !error && <UsageStats data={points} /> : <>
      {Object.keys(labels).map(metric => <ResourceChart key={metric} metric={metric} points={points || []}
        minutes={minutes} limits={limits?.[metric]} />)}
      <p>100% CPU equals one core. CPU and memory refresh about every 10 seconds.
        Disk includes writable layers and attached volumes, even on stopped servers.
        {point?.diskTime ? ' Last disk scan ' + new Date(point.diskTime).toLocaleTimeString() + '.' : ' Disk scan unavailable or pending.'}
      </p>
      </>}
    </>
  )
}

export default function MetricsDialog({ id, title, resources, close }) {
  const [tab, setTab] = useState('Live graphs')
  const [busy, setBusy] = useState(false)
  const { data } = resources
  const relevant = event => id === 'all' || event.id === id
  const active = data?.active?.filter(relevant) || []
  const events = data?.events?.filter(relevant) || []
  const settings = data?.settings?.[id]
  const point = data?.current?.[id]
  return (
    <Dialog className="metrics-dialog" aria-labelledby="metrics-title" busy={busy} close={close}>
      <div className="line">
        <h2 id="metrics-title">{title}</h2>
        <button className="icon" disabled={busy} aria-label="Close" onClick={close}><Icon name="close" /></button>
      </div>
      <div className="setup-switch">
        {['Live graphs', ...(id === 'all' ? ['Memory budget'] : ['Usage', 'Alert settings']), 'History'].map(t =>
          <button disabled={busy} type="button" key={t} aria-pressed={tab === t} onClick={() => setTab(t)}>{t}</button>)}
      </div>
      {data?.error && <p role="alert">{data.error}</p>}
      {tab !== 'History' && active.map(e => <div key={eventKey(e)} className={'resource-alert ' + e.level}>
        {describe(e)} · triggered {new Date(e.time).toLocaleTimeString()}
      </div>)}
      {tab === 'Live graphs' && <Charts id={id} point={point} limits={settings?.limits} />}
      {tab === 'Usage' && <Charts key={id} id={id} point={point} usage />}
      <div hidden={tab === 'Live graphs' || tab === 'History' || tab === 'Usage'}>
        {data?.settings && (id === 'all' || point) ?
          <AlertSettings id={id} resources={resources} initial={settings} busy={busy} setBusy={setBusy} /> :
          <p>Waiting for this server’s first sample…</p>}
      </div>
      {tab === 'History' && <>
        <h3>Recent alert events</h3>
        {!events.length && <p>No alerts recorded.</p>}
        {events.map(e => <div className={'resource-alert ' + e.level} key={eventKey(e)}>
          {describe(e)}<small>{new Date(e.time).toLocaleString()}</small>
        </div>)}
      </>}
    </Dialog>
  )
}
