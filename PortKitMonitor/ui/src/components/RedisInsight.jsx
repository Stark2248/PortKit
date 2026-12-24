import React, { useState } from 'react'
import { isStopped } from '../servers.js'
import { changeServer } from '../api/monitor.js'

export default function RedisInsight({ server, onChange }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const { id, state, health, redisInsightBundled, redisInsightUrl } = server

  async function start() {
    setBusy(true)
    setError('')
    try {
      await changeServer(id, 'start')
      await onChange()
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy(false)
    }
  }

  if (!redisInsightBundled) {
    return <section className="desktop">
      <strong>RedisInsight</strong>
      <p>This older server has no bundled UI. Use the connection kit below or create a new Redis server with RedisInsight.</p>
    </section>
  }
  return (
    <section className="desktop">
      <div className="line">
        <strong>RedisInsight</strong>
        <small>Read &amp; write</small>
      </div>
      <p>Browse keys, edit values and run commands on this Redis server.</p>
      <div className="client-actions">
        {isStopped(state) ? (
          <button type="button" disabled={busy} onClick={start}>{busy ? 'Starting…' : 'Start Redis'}</button>
        ) : redisInsightUrl ? (
          <a href={redisInsightUrl} target="_blank" rel="noopener noreferrer">Open RedisInsight ↗</a>
        ) : (
          <small role="status">{health === 'unhealthy' || health === 'healthy'
            ? 'RedisInsight is unavailable. Check the Docker container logs.'
            : 'Waiting for Redis and RedisInsight…'}</small>
        )}
      </div>
      {error && <p role="alert">{error}</p>}
      <small>RedisInsight starts and stops with Redis. On first use, review its terms in the new tab.</small>
    </section>
  )
}
