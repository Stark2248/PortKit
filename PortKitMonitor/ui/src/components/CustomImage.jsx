import React, { useState } from 'react'
import { startImage } from '../api/monitor.js'
import ProvisionProgress from './ProvisionProgress'
import ConnectionKit from './ConnectionKit'

export function CustomConnection({ server }) {
  const address = '127.0.0.1:' + server.port
  const text = ['IMAGE=' + server.image, 'HOST=127.0.0.1', 'PORT=' + server.port,
    'CONTAINER_PORT=' + server.containerPort].join('\n')
  return (
    <section className="custom-image">
      <h3>{server.image}</h3>
      <p>{address} → container port {server.containerPort}/tcp</p>
      {server.state === 'running' ? (
        <p>If the server speaks HTTP, <a href={'http://' + address + '/'} target="_blank" rel="noopener noreferrer">open {address} ↗</a>.</p>
      ) : <p>The server is stopped. Start it from the dashboard to connect.</p>}
      <ConnectionKit kit={{ file: '.env.portkit', text }} />
    </section>
  )
}

export default function CustomImage({ item, busy, setBusy, onBack, onStarted, onChange }) {
  const [tag, setTag] = useState('latest')
  const [internal, setInternal] = useState(item.name === 'nginx' ? '80' : '')
  const [port, setPort] = useState('')
  const [error, setError] = useState('')
  const [progress, setProgress] = useState(null)
  async function submit(event) {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    setProgress(null)
    try {
      const row = await startImage({ repository: item.name, tag: tag.trim(), containerPort: Number(internal),
        port: port ? Number(port) : null, confirmed: true }, setProgress)
      onStarted(row)
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy(false)
      onChange()
    }
  }
  return (
    <form className="custom-image" onSubmit={submit}>
      <fieldset disabled={busy}>
        <h3>{item.name}</h3>
        <p>{item.official ? 'Docker Official Image' : 'Check that you trust this publisher.'}{' '}
          <a href={item.url + '/tags'} target="_blank" rel="noopener noreferrer">View tags ↗</a></p>
        <div className="formrow">
          <label>Image tag<input required maxLength={128} value={tag} onChange={(e) => setTag(e.target.value)} /></label>
        </div>
        <div className="formrow">
          <label>Host port (optional)<input type="number" min="1" max="65535" placeholder="Auto"
            value={port} onChange={(e) => setPort(e.target.value)} /></label>
          <label>Container port (TCP)<input type="number" min="1" max="65535" required placeholder="e.g. 80"
            value={internal} onChange={(e) => setInternal(e.target.value)} /></label>
        </div>
        <p>Use the port the application listens on inside Docker. Check the <a href={item.url} target="_blank" rel="noopener noreferrer">image documentation ↗</a> if unsure.</p>
        <div className="custom-summary">
          <strong>{item.name}:{tag}</strong>
          <code>127.0.0.1:{port || 'Auto'} → {internal || '?'}/tcp</code>
        </div>
        <p>This runs the image’s default command on your machine. PortKit reuses cached tags and adds no environment variables or persistent volume. Dropping the container removes files stored inside it.</p>
        {error && <p role="alert">{error}</p>}
        {busy && <ProvisionProgress state={progress} />}
        <div className="footer">
          <button type="button" onClick={onBack}>Back to results</button>
          <button type="submit" className="primary" disabled={busy || !tag.trim() || !internal}>{busy ? 'Starting…' : 'Start server'}</button>
        </div>
      </fieldset>
    </form>
  )
}
