import React, { useState } from 'react'
import { labels } from '../metrics.js'

export default function AlertSettings({ id, resources, initial, busy, setBusy }) {
  const global = id === 'all'
  const metrics = global ? ['memory'] : Object.keys(labels)
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [unit, setUnit] = useState(1)
  const [values, setValues] = useState(initial?.limits || {})
  const [seconds, setSeconds] = useState(initial?.seconds ?? 60)
  function changeUnit(next) {
    const converted = { ...values }
    for (const metric of metrics.filter(m => m !== 'cpu')) {
      converted[metric] = {}
      for (const key of ['warning','critical']) {
        const value = values[metric]?.[key]
        if (value) converted[metric][key] = Number(value) * unit / next
      }
    }
    setValues(converted)
    setUnit(next)
  }
  async function submit(event) {
    event.preventDefault()
    const limits = {}
    setError('')
    setMessage('')
    for (const metric of metrics) {
      const scale = metric === 'cpu' ? 1 : unit
      const number = key => values[metric]?.[key] ? Number(values[metric][key]) * scale : null
      const warning = number('warning'), critical = number('critical')
      if (warning != null && critical != null && warning >= critical) {
        setError(labels[metric] + ' warning must be lower than ' + (global ? 'the budget.' : 'critical.'))
        return
      }
      if (warning || critical) limits[metric] = { warning, critical }
    }
    setBusy(true)
    try {
      await resources.save(id, { limits, seconds })
      setMessage(Object.keys(limits).length ? 'Saved. Monitoring starts with the next reading.' : 'Alerts disabled for this scope.')
    } catch (e) { setError(e.message) }
    finally { setBusy(false) }
  }
  async function notifications() {
    if (resources.notify) return resources.setNotify(false)
    try {
      if (await Notification.requestPermission() === 'granted') {
        resources.setNotify(true)
        setError('')
      } else setError('Browser notifications are blocked. Dashboard alerts remain available.')
    } catch { setError('This browser does not support desktop notifications.') }
  }
  return (
    <form onSubmit={submit} onChange={() => setMessage('')}>
      <fieldset disabled={busy}>
        <div className="line">
          <h3>{global ? 'Combined memory budget' : 'Server thresholds'}</h3>
          <select aria-label="Memory and disk units" value={unit} onChange={e => changeUnit(Number(e.target.value))}>
            <option value="1">MiB</option><option value="1024">GiB</option>
          </select>
        </div>
        <p>{global ? 'Counts all running PortKit servers and their companion containers.' : 'CPU uses 100% per core. Memory and disk include the companion UI.'} Leave a field blank to disable it.</p>
        <div className="thresholds">
          <span>Resource</span><span>Warning</span><span>{global ? 'Budget' : 'Critical'}</span>
          {metrics.map(metric => (
            <React.Fragment key={metric}>
              <strong>{labels[metric]} {metric === 'cpu' ? '%' : unit === 1 ? 'MiB' : 'GiB'}</strong>
              {['warning','critical'].map(key => <input key={key} type="number" min="0.000000001" step="any"
                placeholder="Off" aria-label={labels[metric] + ' ' + (global && key === 'critical' ? 'budget' : key)}
                value={values[metric]?.[key] ?? ''} onChange={e => setValues({ ...values,
                  [metric]: { ...values[metric], [key]: e.target.value } })} />)}
            </React.Fragment>
          ))}
        </div>
        <label className="line alert-delay">Trigger after
          <select value={seconds} onChange={e => setSeconds(Number(e.target.value))}>
            <option value={0}>First reading</option><option value={30}>30 seconds</option>
            <option value={60}>1 minute</option><option value={300}>5 minutes</option>
          </select>
        </label>
        <p>Alerts only. Servers keep running. Alerts clear 5% below the threshold. Disk checks run about every five minutes.</p>
        {typeof Notification !== 'undefined' && <button type="button" onClick={notifications}>
          {resources.notify ? 'Disable' : 'Enable'} desktop alerts for this tab
        </button>}
        {error && <p role="alert">{error}</p>}
        {message && <p role="status">{message}</p>}
        <div className="footer">
          <button type="button" onClick={() => { setValues({}); setMessage('Save to disable these alerts.') }}>Clear thresholds</button>
          <button type="submit" className="primary">{busy ? 'Saving…' : 'Save alerts'}</button>
        </div>
      </fieldset>
    </form>
  )
}
