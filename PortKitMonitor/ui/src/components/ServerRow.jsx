import React, { useState } from 'react'
import Icon from './Icon'
import { isDatabase, isStopped } from '../servers.js'
import { ResourceStrip } from './ResourceStrip'
export default function ServerRow({
  server: r,
  name,
  busy,
  offline,
  perform,
  onConnect,
  onLogs,
  onDrop,
  onData,
  metrics,
  alerts,
  onMetrics,
  workspaces = [],
  workspaceId = '',
  onMoveWorkspace,
}) {
  const [dragging, setDragging] = useState(false)
  const running = r.state === 'running',
    stopped = isStopped(r.state)
  const restarting = busy === 'restart:' + r.id
  const status = restarting ? 'Restarting' : running
    ? r.health === 'healthy'
      ? 'Running'
      : r.health || 'Running'
    : stopped
      ? 'Stopped'
      : r.state
  const canDrag = !!onMoveWorkspace && !busy
  const linked = workspaces.filter(ws => ws.serverIds.includes(r.id))
  const shared = linked.length > 1
  const affected = shared ? ' This affects all linked workspaces: ' + linked.map(ws => ws.name).join(', ') + '.' : ''
  const released = linked.find(ws => ws.id === workspaceId)?.releasedIds?.includes(r.id)
  return (
    <article
      className={'grid' + (dragging ? ' dragging' : '')}
      draggable={canDrag}
      onDragStart={(e) => {
        setDragging(true)
        e.dataTransfer.effectAllowed = 'move'
        e.dataTransfer.setData('text/portkit-server', r.id)
        e.dataTransfer.setData('text/plain', r.id)
      }}
      onDragEnd={() => setDragging(false)}
    >
      <div className="identity">
        {workspaces.length > 0 && (
          <span className="drag-handle" title="Drag to a workspace" aria-hidden="true">⋮⋮</span>
        )}
        <span className={'badge ' + r.service}>
          <Icon name={isDatabase(r.service) || ['mysql', 'mongodb'].includes(r.service) ? 'db' : 'logo'} />
        </span>
        <div>
          <strong>{name}{r.version && ' ' + r.version}</strong>
          <small title={r.dir}>{r.project}</small>
          {workspaces.length > 0 && onMoveWorkspace && (
            <details className="workspace-select">
              <summary aria-label={'Manage workspaces for ' + name + ' on port ' + r.port}>
                {shared ? 'Shared · ' + linked.length + ' workspaces' : 'Workspaces'}
              </summary>
              {workspaces.map(ws => (
                <label key={ws.id}>
                  <input type="checkbox" checked={ws.serverIds.includes(r.id)} disabled={!!busy || !!offline}
                    onChange={e => onMoveWorkspace(r.id, ws.id, !e.target.checked)} />
                  {ws.name}{ws.releasedIds?.includes(r.id) ? ' (released)' : ''}
                </label>
              ))}
            </details>
          )}
          {running && released && <small>Released here · Start all to rejoin</small>}
        </div>
      </div>
      <code className="port">{r.port}</code>
      <span className={'status ' + (status === 'Running' ? 'ok' : stopped ? '' : 'warn')}>
        {status}
      </span>
      <div className="auto">
        {r.service === 'custom' ? <small>TCP → {r.containerPort}</small> : <>
        <select
          title="Stop after this long without incoming traffic or open client connections"
          aria-label={'Auto-stop on port ' + r.port}
          disabled={!running || !!busy}
          value={r.enabled ? r.duration || 60 : 0}
          onChange={(e) => perform(r, 'auto-stop', Number(e.target.value))}
        >
          <option value={0}>Never</option>
          <option value={30}>30 min</option>
          <option value={60}>1 hour</option>
          <option value={240}>4 hours</option>
          <option value={480}>8 hours</option>
        </select>
        {r.enabled && (
          <small>
            {r.warning ||
              (r.busy
                ? 'Connected'
                : r.remaining == null
                  ? 'Waiting'
                  : Math.ceil(r.remaining / 60000) + ' min left')}
          </small>
        )}
        </>}
      </div>
      <div className="actions">
        <button disabled={!!busy} onClick={onConnect}>
          <Icon name="code" />
          Connect
        </button>
        <button disabled={!!busy} onClick={onLogs} aria-label={'View logs for ' + name + ' on port ' + r.port}>
          <Icon name="logs" />
          Logs
        </button>
        <button disabled={!!busy || !!offline || (r.service === 'custom' && !r.volume)} onClick={onData}
          title={r.service === 'custom' && !r.volume ? 'This image has no PortKit data volume' : 'Snapshots, restore, reset and seed files'}
          aria-label={'Manage data for ' + name + ' on port ' + r.port}>
          <Icon name="db" />
          Data
        </button>
        <button
          className="restart"
          disabled={!!busy || !!offline || !running}
          aria-label={'Restart ' + name + ' on port ' + r.port}
          title={running ? 'Restart this server' : 'Start the server before restarting it'}
          onClick={() => {
            if (confirm('Restart ' + name + ' on port ' + r.port + '?' + affected + ' Connected clients will disconnect.'))
              perform(r, 'restart')
          }}
        >
          <Icon name="refresh" />
          Restart
        </button>
        <button
          className={running ? 'stop' : 'start'}
          disabled={!!busy || (!running && !stopped)}
          onClick={() => {
            if (
              !running ||
              confirm(
                'Stop ' + name + ' on port ' + r.port + '?' + affected + ' Connected clients will disconnect.',
              )
            )
              perform(r, running ? 'stop' : 'start')
          }}
        >
          <Icon name={running ? 'stop' : 'start'} />
          {busy === r.id ? 'Wait…' : running ? 'Stop' : 'Start'}
        </button>
        <button
          className="drop"
          disabled={!!busy || !!offline}
          aria-label={'Drop server on port ' + r.port}
          onClick={onDrop}
        >
          <Icon name="trash" />
          Drop
        </button>
      </div>
      <ResourceStrip point={metrics} alerts={alerts} open={onMetrics} name={name + ' on port ' + r.port} />
    </article>
  )
}
