import React, { useState } from 'react'
import Dialog from '../components/Dialog'
import Icon from '../components/Icon'
export default function DropDialog({ row, name, close, onDrop, workspaces = [] }) {
  const [erase, setErase] = useState(false),
    [typed, setTyped] = useState('')
  const [pending, setPending] = useState(false)
  async function confirmDrop() {
    if (pending || (erase && typed !== row.port)) return
    setPending(true)
    await onDrop({ confirmed: true, port: row.port, deleteData: erase, typedPort: typed })
    close()
  }
  return (
    <Dialog
      className="confirm-drop"
      aria-labelledby="drop-title"
      aria-describedby="drop-effect"
      busy={pending}
      close={close}
    >
      <div className="line">
        <h2 id="drop-title">Drop this server?</h2>
        <button className="icon" aria-label="Close" disabled={pending} onClick={close}>
          <Icon name="close" />
        </button>
      </div>
      {workspaces.length > 1 && <p role="alert">Dropping this shared server affects all linked workspaces: {workspaces.map(w => w.name).join(', ')}. Uncheck a workspace instead to unlink it.</p>}
      <div className="drop-target">
        <strong>{name}</strong>
        <code>127.0.0.1:{row.port}</code>
        <small>Project · {row.project}</small>
      </div>
      <p id="drop-effect">
        PortKit will stop and remove this container. Connected clients will disconnect. Other
        servers will stay as they are.
      </p>
      <fieldset disabled={pending}>
        {row.service === 'custom' && !row.volume ? (
          <p>Files in this container will be lost. PortKit has no managed data volume for this image. Docker volumes created by the image will remain detached.</p>
        ) : <>
        <label className="erase">
          <input
            type="checkbox"
            checked={erase}
            onChange={(e) => {
              setErase(e.target.checked)
              setTyped('')
            }}
          />
          Also permanently delete this server’s data
        </label>
        {erase ? (
          <div className="danger-zone">
            <label>
              Data deletion cannot be undone. Type <b>{row.port}</b> to confirm.
              <input
                type="text"
                inputMode="numeric"
                autoComplete="off"
                value={typed}
                onChange={(e) => setTyped(e.target.value)}
              />
            </label>
          </div>
        ) : (
          <p>
            Data will be kept in Docker. Recreating the same service in the same project can reuse
            it.
          </p>
        )}
        </>}
        <div className="footer">
          <button onClick={close}>Cancel</button>
          <button
            className="danger"
            disabled={pending || (erase && typed !== row.port)}
            onClick={confirmDrop}
          >
            {pending ? 'Dropping…' : erase ? 'Drop and delete data' : 'Drop server'}
          </button>
        </div>
      </fieldset>
    </Dialog>
  )
}
