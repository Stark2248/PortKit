import React, { useState } from 'react'
import Dialog from '../components/Dialog'

const COLORS = ['#6355d8', '#2563eb', '#059669', '#d97706', '#dc2626', '#0891b2', '#7c3aed', '#475569']

export default function WorkspaceDialog({ workspace, busy, onSave, onDelete, close }) {
  const editing = !!workspace
  const [name, setName] = useState(workspace?.name || '')
  const [description, setDescription] = useState(workspace?.description || '')
  const [color, setColor] = useState(workspace?.color || COLORS[0])
  const [error, setError] = useState('')

  async function submit(e) {
    e.preventDefault()
    setError('')
    try {
      await onSave({ name, description, color })
      close()
    } catch (err) {
      setError(err.message)
    }
  }

  async function handleDelete() {
    if (!confirm('Delete workspace "' + workspace.name + '"? Assigned servers will move to Unassigned and Docker data will be kept.')) return
    setError('')
    try {
      await onDelete(workspace.id)
      close()
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <Dialog aria-labelledby="workspace-dialog-title" close={close}>
      <h2 id="workspace-dialog-title">{editing ? 'Edit workspace' : 'New workspace'}</h2>
      <p className="note">
        Group servers by project for easier filtering, bulk start/stop, resource totals, and combined connection kits.
        Docker volumes and existing project files are not changed.
      </p>
      <form onSubmit={submit}>
        <div className="formrow">
          <label>Workspace name
            <input
              type="text"
              value={name}
              maxLength={60}
              required
              autoFocus
              placeholder="e.g. Microbase Project"
              onChange={(e) => setName(e.target.value)}
            />
          </label>
        </div>
        <div className="formrow">
          <label>Description (optional)
            <input
              type="text"
              value={description}
              maxLength={200}
              placeholder="e.g. Event streaming and billing services"
              onChange={(e) => setDescription(e.target.value)}
            />
          </label>
        </div>
        <div className="formrow">
          <span className="field-label">Color</span>
          <div className="color-swatches" role="radiogroup" aria-label="Workspace color">
            {COLORS.map((swatch) => (
              <button
                key={swatch}
                type="button"
                className={'swatch' + (color === swatch ? ' selected' : '')}
                style={{ background: swatch }}
                role="radio"
                aria-checked={color === swatch}
                aria-label={'Select color ' + swatch}
                onClick={() => setColor(swatch)}
              />
            ))}
          </div>
        </div>
        {error && <p role="alert">{error}</p>}
        <div className="footer">
          {editing && (
            <button type="button" className="stop" disabled={busy} onClick={handleDelete}>
              Delete workspace
            </button>
          )}
          <button type="button" disabled={busy} onClick={close}>Cancel</button>
          <button type="submit" className="primary" disabled={busy || !name.trim()}>
            {editing ? 'Save changes' : 'Create workspace'}
          </button>
        </div>
      </form>
    </Dialog>
  )
}
