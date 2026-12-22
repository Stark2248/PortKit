import React, { useEffect, useRef, useState } from 'react'
import Dialog from '../components/Dialog'
import { checkUpdates, installUpdate, runningVersion, uploadUpdate } from '../api/monitor.js'

export default function UpdateDialog({ close }) {
  const [info, setInfo] = useState()
  const [error, setError] = useState('')
  const [busy, setBusy] = useState('Checking for updates…')
  const [confirm, setConfirm] = useState(false)
  const [copied, setCopied] = useState(false)
  const picker = useRef(null)
  const [fileLabel, setFileLabel] = useState('')
  async function selectFile(event) {
    const file = event.target.files?.[0]
    if (!file) return
    event.target.value = ''
    setInfo(null)
    setConfirm(false)
    setFileLabel('')
    setError('')
    if (!file.name.toLowerCase().endsWith('.portkit') || file.size > 64 * 1024 * 1024) {
      setError('Choose a .portkit file up to 64 MiB.')
      return
    }
    setBusy('Verifying the selected file…')
    try {
      const preview = await uploadUpdate(file)
      setInfo(preview)
      setFileLabel(file.name + ' · ' + (file.size / 1048576).toFixed(1) + ' MiB')
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }
  async function copyPath() {
    try {
      await navigator.clipboard.writeText(info.folder)
      setCopied(true)
      setTimeout(() => setCopied(false), 2000)
    } catch {
      setError('Clipboard unavailable. Select the folder path above to copy it manually.')
    }
  }
  async function check() {
    setFileLabel('')
    setConfirm(false)
    setError('')
    setInfo(null)
    setBusy('Checking for updates…')
    try {
      setInfo(await checkUpdates())
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }
  useEffect(() => { check() }, [])

  async function apply() {
    setError('')
    setConfirm(false)
    setBusy('Verifying the release and restarting PortKit…')
    try {
      await installUpdate(info.fingerprint, !!fileLabel)
      for (let attempt = 0; attempt < 110; attempt++) {
        await new Promise((resolve) => setTimeout(resolve, 1000))
        try {
          if ((await runningVersion()) === info.available.version) {
            window.location.reload()
            return
          }
        } catch {
          // The local API is unavailable while the monitor restarts.
        }
      }
      setError('Could not confirm the new version. Reopen PortKit Monitor and check monitor.log.')
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy('')
    }
  }

  return (
    <Dialog className="update-dialog" aria-labelledby="updates-title" busy={!!busy} close={close}>
      <h2 id="updates-title">PortKit updates</h2>
      {info && <p>Current version · {info.current}</p>}
      {!confirm && (
        <>
          <div className="update-actions">
            <button disabled={!!busy} onClick={check}>Check for updates</button>
            <button disabled={!!busy} onClick={() => picker.current.click()}>Update from file</button>
            <input ref={picker} type="file" accept=".portkit" hidden aria-label="PortKit update file"
              onChange={selectFile} />
          </div>
          <p>Select a signed .portkit file to review it locally before installing.</p>
        </>
      )}
      {info?.available && (
        <section>
          {fileLabel && <p>{fileLabel}</p>}
          <strong>Version {info.available.version} · Signature verified</strong>
          <p className="release-notes">{info.available.notes}</p>
          {info.installed ? (
            <p>Updating restarts the monitor and clears auto-stop timers. Docker servers keep
              their current state and data.</p>
          ) : (
            <p>This is a development build. Use the installed monitor to apply updates.</p>
          )}
        </section>
      )}
      {info && !info.available && <p>No newer release found in this folder.</p>}
      {info && !fileLabel && !confirm && (
        <details>
          <summary>Update folder</summary>
          <code>{info.folder}</code>
          <button disabled={!!busy} onClick={copyPath}>{copied ? 'Copied' : 'Copy folder path'}</button>
        </details>
      )}
      {busy && <p role="status">{busy}</p>}
      {error && <p role="alert">{error}</p>}
      {confirm && <p>Install version {info.available.version} and restart now?</p>}
      <div className="footer">
        <button disabled={!!busy} onClick={close}>{confirm ? 'Cancel' : 'Close'}</button>
        {info?.installed && info.available && (
          <button disabled={!!busy} className="primary" onClick={confirm ? apply : () => setConfirm(true)}>
            {confirm ? 'Install and restart' : 'Update'}
          </button>
        )}
      </div>
    </Dialog>
  )
}
