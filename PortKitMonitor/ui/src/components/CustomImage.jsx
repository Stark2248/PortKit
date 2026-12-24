import React, { useState } from 'react'
import { startImage } from '../api/monitor.js'
import { isSecret, parseVariables } from '../servers.js'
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

// Never repeats a value that looks like a secret.
export function VariableSummary({ text }) {
  let values
  try { values = Object.entries(parseVariables(text)) } catch (e) { return <small role="alert">{e.message}</small> }
  return values.map(([key, value]) => <code key={key}>{key}={isSecret(key) ? '••••••' : value}</code>)
}

export default function CustomImage({ item, busy, setBusy, onBack, onStarted, onChange }) {
  const [tag, setTag] = useState('latest')
  const [internal, setInternal] = useState(item.name === 'nginx' ? '80' : '')
  const [port, setPort] = useState('')
  const [variables, setVariables] = useState('')
  const [volumeName, setVolumeName] = useState('')
  const [volumePath, setVolumePath] = useState('')
  const [command, setCommand] = useState('')
  const [error, setError] = useState('')
  const [progress, setProgress] = useState(null)
  async function submit(event) {
    event.preventDefault()
    if (busy) return
    setBusy(true)
    setError('')
    setProgress(null)
    try {
      const environment = parseVariables(variables)
      const options = {}
      if (Object.keys(environment).length) options.environment = environment
      if (volumeName.trim() || volumePath.trim()) Object.assign(options, { volumeName: volumeName.trim(), volumePath: volumePath.trim() })
      if (command.trim()) options.command = command.split('\n').map((part) => part.replace(/\r$/, '')).filter(Boolean)
      const row = await startImage({ ...options, repository: item.name, tag: tag.trim(), containerPort: Number(internal),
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
        <details>
          <summary>Variables, storage and command (optional)</summary>
          <label>Environment variables, one NAME=value per line
            <textarea rows={4} spellCheck={false} autoComplete="off" value={variables} onChange={(e) => setVariables(e.target.value)} /></label>
          <div className="formrow">
            <label>Volume name<input maxLength={40} placeholder="e.g. files" value={volumeName} onChange={(e) => setVolumeName(e.target.value)} /></label>
            <label>Container path<input placeholder="e.g. /var/lib/data" value={volumePath} onChange={(e) => setVolumePath(e.target.value)} /></label>
          </div>
          <label>Command, one argument per line
            <textarea rows={2} spellCheck={false} value={command} onChange={(e) => setCommand(e.target.value)} /></label>
        </details>
        <div className="custom-summary">
          <strong>{item.name}:{tag}</strong>
          <code>127.0.0.1:{port || 'Auto'} → {internal || '?'}/tcp</code>
          <VariableSummary text={variables} />
          {volumeName.trim() && volumePath.trim() && <code>{volumeName.trim()} → {volumePath.trim()}</code>}
        </div>
        <p>This runs the image on your machine. PortKit reuses cached tags. Only files in the named volume survive when you drop the server.</p>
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
