import React from 'react'
import Icon from './Icon'
import { isDatabase } from '../servers.js'
import { ResourceStrip } from './ResourceStrip'
export default function ServerRow({ server: r, name, busy, offline, perform, onConnect, onLogs, onDrop, metrics, alerts, onMetrics }) {
  const running = r.state === 'running',
    stopped = r.state === 'exited'
  const restarting = busy === 'restart:' + r.id
  const status = restarting ? 'Restarting' : running
    ? r.health === 'healthy'
      ? 'Running'
      : r.health || 'Running'
    : stopped
      ? 'Stopped'
      : r.state
  return (
    <article className="grid">
      <div className="identity">
        <span className={'badge ' + r.service}>
          <Icon name={isDatabase(r.service) || ['mysql', 'mongodb'].includes(r.service) ? 'db' : 'logo'} />
        </span>
        <div>
          <strong>{name}</strong>
          <small title={r.dir}>{r.project}</small>
        </div>
      </div>
      <code className="port">{r.port}</code>
      <span className={'status ' + (status === 'Running' ? 'ok' : stopped ? '' : 'warn')}>
        {status}
      </span>
      <div className="auto">
        {r.service === 'custom' ? <small>TCP → {r.containerPort}</small> : <>
        <label title="Stop after one hour without incoming traffic or open client connections">
          <input
            type="checkbox"
            role="switch"
            aria-label={'Auto-stop after 1 hour on port ' + r.port}
            disabled={!running || !!busy}
            checked={!!r.enabled}
            onChange={() => perform(r, r.enabled ? 'disable' : 'enable')}
          />
          <span>Auto-stop · 1h</span>
        </label>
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
        <button
          className="restart"
          disabled={!!busy || !!offline || !running}
          aria-label={'Restart ' + name + ' on port ' + r.port}
          title={running ? 'Restart this server' : 'Start the server before restarting it'}
          onClick={() => {
            if (confirm('Restart ' + name + ' on port ' + r.port + '? Connected clients will disconnect.'))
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
                'Stop ' + name + ' on port ' + r.port + '? Connected clients will disconnect.',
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
