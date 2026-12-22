import React from 'react'
import Dialog from '../components/Dialog'
import { useMonitorExit } from '../hooks/useMonitorExit.js'

export default function ExitDialog({ launcher, close, onExit }) {
  const { pending, error, exit } = useMonitorExit(onExit)
  return (
    <Dialog className="confirm-drop" aria-labelledby="exit-title" busy={pending} close={close}>
      <h2 id="exit-title">Exit PortKit Monitor?</h2>
      <p>
        Running Docker servers will stay on. Auto-stop timers will be cleared, and the CLI will be
        unavailable until you restart the monitor.
      </p>
      <p>
        To start again, open <strong>{launcher}</strong>.
      </p>
      {error && <p role="alert">{error}</p>}
      <div className="footer">
        <button disabled={pending} onClick={close}>
          Cancel
        </button>
        <button className="danger" disabled={pending} onClick={exit}>
          {pending ? 'Exiting…' : 'Exit Monitor'}
        </button>
      </div>
    </Dialog>
  )
}
