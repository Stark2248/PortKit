import React, { useLayoutEffect, useMemo, useRef, useState } from 'react'
import Dialog from '../components/Dialog'
import Icon from '../components/Icon'
import { download } from '../download.js'
import { filterLogs } from '../logs.js'
import { useLogs } from '../hooks/useLogs.js'

const labels = {
  connecting: 'Connecting…', live: 'Live', history: 'Saved logs', ended: 'Stream ended',
  disconnected: 'Disconnected', paused: 'Paused',
}

export default function LogsDialog({ server, name, close }) {
  const { entries, state, error, paused, pause, resume, reconnect } = useLogs(server.id)
  const [query, setQuery] = useState('')
  const [level, setLevel] = useState('all')
  const [follow, setFollow] = useState(true)
  const viewport = useRef(null)
  const visible = useMemo(() => filterLogs(entries, query, level), [entries, query, level])
  const mode = paused ? 'paused' : state
  useLayoutEffect(() => {
    if (follow) viewport.current.scrollTop = viewport.current.scrollHeight
  }, [visible, follow])
  function save() {
    download({
      file: 'portkit-' + server.service + '-' + server.port + '.log',
      text: visible.map((entry) => entry.raw).join('\n'),
    })
  }
  return (
    <Dialog className="logs-dialog" aria-labelledby="logs-title" close={close}>
      <div className="line">
        <h2 id="logs-title">Container logs</h2>
        <button className="icon" aria-label="Close logs" onClick={close}><Icon name="close" /></button>
      </div>
      <div className="logs-meta">
        <strong>{name} · {server.port}</strong>
        <span>{server.project}</span>
        <span role="status" className={'status ' + (mode === 'live' ? 'ok' : '')}>{labels[mode]}</span>
      </div>
      <div className="logs-tools">
        <div className="search">
          <Icon name="search" />
          <input type="search" aria-label="Search logs" placeholder="Search logs" value={query}
            onChange={(e) => setQuery(e.target.value)} />
        </div>
        <select aria-label="Filter logs by severity" value={level} onChange={(e) => setLevel(e.target.value)}>
          <option value="all">All lines</option>
          <option value="error">Errors</option>
          <option value="warning">Warnings</option>
          <option value="other">Other lines</option>
        </select>
        {paused || state === 'live' ? (
          <button onClick={() => {
            if (paused) { setFollow(true); resume() } else pause()
          }}>{paused ? 'Resume' : 'Pause'}</button>
        ) : (
          <button disabled={state === 'connecting'} onClick={() => { setFollow(true); reconnect() }}>
            <Icon name="refresh" />{state === 'history' ? 'Refresh' : 'Reconnect'}
          </button>
        )}
        <button disabled={!visible.length} onClick={save} title="Download the lines matching your filters">
          <Icon name="download" />Download
        </button>
      </div>
      {error && <p role="alert">{error}</p>}
      <div className="logs-viewport" ref={viewport} tabIndex={0} role="region" aria-label="Container output"
        onScroll={(e) => {
          const box = e.currentTarget
          setFollow(box.scrollHeight - box.scrollTop - box.clientHeight < 24)
        }}>
        {!visible.length && <div className="logs-empty">
          {entries.length ? 'No lines match your filters.' : state === 'connecting' ? 'Opening logs…'
            : state === 'live' ? 'Waiting for output…' : 'No log lines to show.'}
        </div>}
        {visible.map(({ key, time, message, level }) => (
          <div key={key} className={'log-line log-' + level}>
            <time dateTime={time} title={time}>{time.slice(11, 23)}</time>
            <span>{message}</span>
          </div>
        ))}
      </div>
      <div className="logs-caption">
        <span>{visible.length} of {entries.length} lines · UTC · Latest 2,000 kept</span>
        {!follow && <button onClick={() => setFollow(true)}>Jump to latest ↓</button>}
      </div>
      <small>Downloads include matching lines only. Check logs for credentials before sharing.</small>
    </Dialog>
  )
}
