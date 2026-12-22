import React, { useState } from 'react'
import Icon from './Icon'
import ServerRow from './ServerRow'
import { ResourceSummary } from './ResourceStrip'
import { filters, filterServers } from '../servers.js'

export default function ServerList({ rows, title, busy, offline, perform, onConnect, onLogs, onDrop, resources, onMetrics }) {
  const [filter, setFilter] = useState(0)
  const [query, setQuery] = useState('')
  const reset = () => {
    setFilter(0)
    setQuery('')
  }
  const visible = filterServers(rows || [], filters[filter], query, title)
  return (
    <>
      <div className="stats">
        {filters.map(({ label, icon, matches: match }, i) => (
          <button
            key={label}
            className={icon}
            aria-pressed={filter === i}
            onClick={() => {
              setFilter(i)
              setQuery('')
            }}
          >
            <span className="badge">
              <Icon name={icon} />
            </span>
            <span>
              {label}
              <b>{offline || !rows ? '–' : rows.filter(match).length}</b>
            </span>
          </button>
        ))}
      </div>
      <ResourceSummary data={resources} open={() => onMetrics()} />
      <section>
        <div className="line toolbar">
          <div className="search">
            <Icon name="search" />
            <input
              aria-label="Search servers"
              type="search"
              placeholder="Search by server, project or port"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </div>
          <button className="refresh" disabled={!!busy} onClick={() => perform()}>
            <Icon name="refresh" />
            {busy === 'refresh' ? 'Refreshing…' : 'Refresh'}
          </button>
        </div>
        <div className="columns grid">
          <span>Server / project</span>
          <span>Port</span>
          <span>Status</span>
          <span>Auto-stop · 1h</span>
          <span>Actions</span>
        </div>
        {!visible.length && (
          <div className="empty">
            {!rows ? (
              'Waiting for the local backend…'
            ) : !rows.length ? (
              'No servers yet. Choose New server to get started.'
            ) : (
              <>
                No matching servers. <button onClick={reset}>Clear filters</button>
              </>
            )}
          </div>
        )}

        {visible.map((row) => (
          <ServerRow
            metrics={resources?.current?.[row.id]}
            alerts={resources?.active?.filter((event) => event.id === row.id)}
            onMetrics={() => onMetrics(row)}
            key={row.id}
            server={row}
            name={title(row)}
            busy={busy}
            offline={offline}
            perform={perform}
            onConnect={() => onConnect(row)}
            onLogs={() => onLogs(row)}
            onDrop={() => onDrop(row)}
          />
        ))}
      </section>
    </>
  )
}
