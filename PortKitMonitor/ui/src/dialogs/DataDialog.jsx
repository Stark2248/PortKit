import React, { useEffect, useState } from 'react'
import Dialog from '../components/Dialog'
import Icon from '../components/Icon'
import { createSnapshot, exportData, importData, listVolumes, resetData, restoreSnapshot, seedServer } from '../api/monitor.js'
import { downloadExport } from '../download.js'
import { canSeed, snapshotsFor } from '../servers.js'

export default function DataDialog({ row, name, close, onChange }) {
  const [items, setItems] = useState(null)
  const [label, setLabel] = useState('')
  const [choice, setChoice] = useState('')
  const [action, setAction] = useState('')
  const [typed, setTyped] = useState('')
  const [keep, setKeep] = useState(true)
  const [file, setFile] = useState(null)
  const [archive, setArchive] = useState(null)
  const [busy, setBusy] = useState('')
  const [error, setError] = useState('')
  const [notice, setNotice] = useState('')
  useEffect(() => {
    let active = true
    listVolumes().then((list) => active && setItems(list)).catch((e) => active && setError(e.message))
    return () => { active = false }
  }, [])
  const snapshots = snapshotsFor(items || [], row)
  const selected = snapshots.some((item) => item.label === choice) ? choice : snapshots[0]?.label || ''
  async function run(message, done, work) {
    setBusy(message)
    setError('')
    setNotice('')
    try {
      const result = await work()
      if (Array.isArray(result)) setItems(result)
      setNotice(done)
      setAction('')
      setTyped('')
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
      onChange()
    }
  }
  const kept = keep ? ' The previous data is in an automatic snapshot.' : ''
  const replace = () => action === 'reset'
    ? run('Resetting…', 'The server now has an empty data volume.' + kept, () => resetData(row.id, typed, keep))
    : action === 'import'
      ? run('Checking and loading ' + archive.name + '…', 'Loaded ' + archive.name + '.' + kept, () => importData(row.id, archive, typed, keep))
      : run('Restoring…', 'Restored ' + selected + '.' + kept, () => restoreSnapshot(row.id, selected, typed, keep))
  return (
    <Dialog aria-labelledby="data-title" busy={!!busy} close={close}>
      <div className="line">
        <h2 id="data-title">Data · {name}</h2>
        <button className="icon" aria-label="Close" disabled={!!busy} onClick={close}><Icon name="close" /></button>
      </div>
      <p>PortKit stops the server while it copies or replaces data, then starts it again.</p>
      <fieldset disabled={!!busy}>
        <h3>Take a snapshot</h3>
        <form className="formrow" onSubmit={(e) => {
          e.preventDefault()
          run('Copying data…', 'Snapshot saved.', () => createSnapshot(row.id, label.trim())).then(() => setLabel(''))
        }}>
          <label>Name (optional)<input type="text" maxLength={40} pattern="[A-Za-z0-9][A-Za-z0-9._\-]*" placeholder="before-migration"
            title="Letters, digits, dots, dashes and underscores" value={label} onChange={(e) => setLabel(e.target.value)} /></label>
          <button type="submit">Take snapshot</button>
        </form>
        {canSeed(row.service) && (
          <>
            <h3>Load a seed file</h3>
            <form className="formrow" onSubmit={(e) => {
              e.preventDefault()
              run('Loading ' + file.name + '…', 'Loaded ' + file.name + '.', () => seedServer(row.id, file))
            }}>
              <label>{row.service === 'mongodb' ? 'JavaScript file' : 'SQL file'}
                <input type="file" accept={row.service === 'mongodb' ? '.js' : '.sql'} onChange={(e) => setFile(e.target.files[0] || null)} /></label>
              <button type="submit" disabled={!file || row.health !== 'healthy'}>Load file</button>
            </form>
          </>
        )}
        <h3>Move data to another computer</h3>
        <div className="formrow">
          <label>Exported data file
            <input type="file" accept=".gz" onChange={(e) => { setArchive(e.target.files[0] || null); setAction('') }} /></label>
          <button type="button" disabled={!archive} onClick={() => { setAction('import'); setTyped('') }}>Import…</button>
          <button type="button" onClick={() => run('Copying data to a file…', 'The browser is saving the file. It holds everything in the database, so keep it private.',
            async () => downloadExport(await exportData(row.id)))}>Export</button>
        </div>
        <h3>Restore or reset</h3>
        <div className="formrow">
          <label>Snapshot
            <select value={selected} disabled={!snapshots.length} onChange={(e) => setChoice(e.target.value)}>
              {!snapshots.length && <option value="">{items ? 'No snapshots yet' : 'Loading…'}</option>}
              {snapshots.map((item) => <option key={item.name}>{item.label}</option>)}
            </select>
          </label>
          <button type="button" disabled={!selected} onClick={() => { setAction('restore'); setTyped('') }}>Restore…</button>
          <button type="button" className="drop" onClick={() => { setAction('reset'); setTyped('') }}>Reset…</button>
        </div>
        {action && (
          <div className="danger-zone">
            <label className="keep-copy">
              <input type="checkbox" checked={keep} onChange={(e) => setKeep(e.target.checked)} />
              <span>Keep the current data as an automatic snapshot</span>
            </label>
            <label>
              {action === 'reset' ? 'This empties the server.' : 'This replaces all current data with ' + (action === 'import' ? archive.name : selected) + '.'}
              {keep ? ' PortKit keeps the last three automatic snapshots.' : ' The current data cannot be recovered.'} Type <b>{row.port}</b> to confirm.
              <input type="text" inputMode="numeric" autoComplete="off" value={typed} onChange={(e) => setTyped(e.target.value)} />
            </label>
            <div className="footer">
              <button type="button" onClick={() => setAction('')}>Cancel</button>
              <button type="button" className="danger" disabled={typed !== row.port} onClick={replace}>{action === 'reset' ? 'Empty server' : 'Replace data'}</button>
            </div>
          </div>
        )}
      </fieldset>
      {busy && <p role="status">{busy}</p>}
      {notice && <p role="status">{notice}</p>}
      {error && <p role="alert">{error}</p>}
    </Dialog>
  )
}
