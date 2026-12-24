import React, { useEffect, useState } from 'react'
import Dialog from '../components/Dialog'
import Icon from '../components/Icon'
import { deleteVolume, listVolumes, recreateVolume } from '../api/monitor.js'
import { format } from '../metrics.js'

const day = (text) => {
  const date = new Date(text)
  return Number.isNaN(date.getTime()) ? 'Unknown date' : date.toLocaleString()
}

export function SavedDataList({ items, busy, onRecreate, onDelete }) {
  const [target, setTarget] = useState(null)
  const [typed, setTyped] = useState('')
  if (!items.length) return <p>No saved data. Drop a server and keep its data, or take a snapshot, to see it here.</p>
  return (
    <ul className="saved-data">
      {items.map((item) => (
        <li key={item.name}>
          <div className="line">
            <div>
              <strong>{item.kind === 'snapshot' ? item.label : item.service}</strong>
              <small>{item.kind === 'snapshot' ? (item.auto ? 'Automatic snapshot of ' : 'Snapshot of ') + item.service + ' · port ' + item.port : item.dir || 'Project folder unknown'}</small>
              <small>{item.size == null ? 'Size unknown' : format('disk', item.size)} · {day(item.created)}</small>
            </div>
            <div className="line">
              {item.recreate && <button disabled={busy} onClick={() => onRecreate(item)}>Recreate server</button>}
              <button className="drop" disabled={busy} aria-label={'Delete ' + item.label} onClick={() => { setTarget(item.name); setTyped('') }}>Delete</button>
            </div>
          </div>
          {target === item.name && (
            <div className="danger-zone">
              <label>
                This cannot be undone. Type <b>{item.label}</b> to delete it.
                <input type="text" autoComplete="off" value={typed} onChange={(e) => setTyped(e.target.value)} />
              </label>
              <div className="footer">
                <button disabled={busy} onClick={() => setTarget(null)}>Cancel</button>
                <button className="danger" disabled={busy || typed !== item.label} onClick={() => onDelete(item, typed)}>Delete permanently</button>
              </div>
            </div>
          )}
        </li>
      ))}
    </ul>
  )
}

export default function SavedDataDialog({ close, onChange }) {
  const [items, setItems] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    listVolumes().then((list) => active && setItems(list)).catch((e) => active && setError(e.message))
    return () => { active = false }
  }, [])
  async function run(work) {
    setBusy(true)
    setError('')
    try {
      setItems(await work())
      onChange()
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <Dialog aria-labelledby="saved-title" busy={busy} close={close}>
      <div className="line">
        <h2 id="saved-title">Saved data</h2>
        <button className="icon" aria-label="Close" disabled={busy} onClick={close}><Icon name="close" /></button>
      </div>
      <p>Data from dropped servers and your snapshots. These use disk space until you delete them.</p>
      {error && <p role="alert">{error}</p>}
      {items ? <SavedDataList items={items} busy={busy} onRecreate={(item) => run(() => recreateVolume(item.name))}
        onDelete={(item, typed) => run(() => deleteVolume(item.name, typed))} /> : !error && <p role="status">Reading Docker volumes…</p>}
      {busy && <p role="status">Working…</p>}
    </Dialog>
  )
}
