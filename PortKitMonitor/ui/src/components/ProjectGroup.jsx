import React, { useState } from 'react'
import Icon from './Icon'
import { isStopped } from '../servers.js'
import { format } from '../metrics.js'

export default function ProjectGroup({
  group,
  busy,
  offline,
  onAll,
  onKit,
  onEdit,
  metrics,
  droppable,
  onDropServer,
  emptyText,
  children,
}) {
  const [open, setOpen] = useState(true)
  const [dragOver, setDragOver] = useState(false)
  const { rows, name, description, color } = group
  const running = rows.filter((row) => row.state === 'running')
  const stopped = rows.filter((row) => isStopped(row.state))
  const members = [...stopped, ...running]
  const released = row => group.releasedIds?.includes(row.id)
  const workspace = group.workspaceId
  const hasManaged = rows.some((row) => row.service !== 'custom')

  const handleDragOver = droppable ? (e) => {
    e.preventDefault()
    e.dataTransfer.dropEffect = 'move'
    if (!dragOver) setDragOver(true)
  } : undefined

  const handleDragLeave = droppable ? (e) => {
    if (!e.currentTarget.contains(e.relatedTarget)) setDragOver(false)
  } : undefined

  const handleDrop = droppable ? (e) => {
    e.preventDefault()
    setDragOver(false)
    const serverId = e.dataTransfer.getData('text/portkit-server') || e.dataTransfer.getData('text/plain')
    if (serverId) onDropServer(serverId)
  } : undefined

  return (
    <div
      className={'project-group' + (dragOver ? ' drop-target' : '')}
      role="group"
      aria-label={(group.workspaceId ? 'Workspace ' : 'Project ') + name}
      onDragOver={handleDragOver}
      onDragLeave={handleDragLeave}
      onDrop={handleDrop}
    >
      <div className="line project-head" style={color ? { borderLeftColor: color, borderLeftWidth: 4, borderLeftStyle: 'solid' } : undefined}>
        <button className="project-name" aria-expanded={open} title={description || group.dir} onClick={() => setOpen(!open)}>
          <span aria-hidden="true">{open ? '▾' : '▸'}</span>
          {color && <span className="workspace-dot" style={{ background: color }} aria-hidden="true" />}
          <strong>{name}</strong>
          <small>{running.length} of {rows.length} running</small>
          {description && <small className="workspace-desc">{description}</small>}
          {metrics && (
            <small className="workspace-metrics">
              CPU {format('cpu', metrics.cpu)} · Mem {format('memory', metrics.memory)} · Disk {format('disk', metrics.disk)}
            </small>
          )}
        </button>
        <div className="line project-actions">
          {onEdit && (
            <button disabled={!!busy} title={'Edit ' + name} aria-label={'Edit ' + name} onClick={onEdit}>
              <Icon name="edit" /><span className="btn-label">Edit</span>
            </button>
          )}
          {onKit && (
            <button
              disabled={!!busy || !hasManaged}
              title={hasManaged ? 'Connection kit for ' + name : 'Add a managed service to generate a connection kit'}
              aria-label={'Connection kit for ' + name}
              onClick={onKit}
            >
              <Icon name="code" /><span className="btn-label">Connection kit</span>
            </button>
          )}
          <button
            disabled={!!busy || !!offline || (!stopped.length && !running.some(released))}
            title={'Start all in ' + name}
            aria-label={'Start all in ' + name}
            onClick={() => onAll(workspace ? members : stopped, 'start', workspace)}
          >
            <Icon name="start" /><span className="btn-label">Start all</span>
          </button>
          <button
            className="stop"
            disabled={!!busy || !!offline || (workspace ? members.every(released) : !running.length)}
            title={'Stop all in ' + name}
            aria-label={'Stop all in ' + name}
            onClick={() => {
              const message = workspace
                ? 'Stop visible services in ' + name + '? Services needed by other workspaces will keep running. Other clients may disconnect.'
                : 'Stop ' + running.length + ' servers in ' + name + '? Connected clients will disconnect.'
              if (confirm(message)) onAll(workspace ? members : running, 'stop', workspace)
            }}
          >
            <Icon name="stop" /><span className="btn-label">Stop all</span>
          </button>
        </div>
      </div>
      {open && (rows.length ? <div className="project-items">{children}</div> : emptyText && <div className="workspace-empty">{emptyText}</div>)}
    </div>
  )
}
