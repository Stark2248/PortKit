import React, { useEffect, useState } from 'react'
import { isStopped } from '../servers.js'
import { changeServer, kafkaUiStatus, startKafkaUi, stopKafkaUi } from '../api/monitor.js'

export default function KafkaUi({ server, onChange }) {
  const { id, state, health, kafkaUiBundled: bundled } = server
  const healthy = state === 'running' && health === 'healthy'
  const [ui, setUi] = useState(null)
  const [pending, setPending] = useState('')
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)

  useEffect(() => {
    if (pending) return
    let active = true
    let timer
    let attempts = 0
    async function check() {
      try {
        const result = await kafkaUiStatus(id)
        if (!active) return
        setUi(result)
        if (result.state === 'starting') {
          if (++attempts >= 60) setError('Kafka UI is taking longer than expected. Check its Docker logs.')
          else timer = setTimeout(check, 1500)
        }
      } catch (e) {
        if (active) setError(e.message)
      }
    }
    check()
    return () => {
      active = false
      clearTimeout(timer)
    }
  }, [id, healthy, pending, revision])

  async function run(action) {
    setPending(action)
    setError('')
    try {
      if (action === 'broker') {
        await changeServer(id, 'start')
        onChange()
      } else {
        setUi(await (action === 'start' ? startKafkaUi(id) : stopKafkaUi(id)))
      }
    } catch (e) {
      setError(e.message)
    } finally {
      setPending('')
    }
  }

  return (
    <section className="desktop">
      <div className="line">
        <strong>Kafka UI</strong>
        <small>Kafbat · {ui?.state === 'legacy' ? 'Read only' : 'Read & write'}</small>
      </div>
      <p>Create topics, publish messages and inspect consumer groups. Changes apply to this broker.</p>
      <div className="client-actions">
        {isStopped(state) && (
          <button type="button" disabled={!!pending} onClick={() => run('broker')}>Start Kafka</button>
        )}
        {!bundled && healthy && ui?.state === 'stopped' && (
          <button type="button" className="primary" disabled={!!pending} onClick={() => run('start')}>
            Start Kafka UI
          </button>
        )}
        {healthy && !pending && ui?.state === 'ready' && (
          <a href={ui.url} target="_blank" rel="noopener noreferrer">Open Kafka UI ↗</a>
        )}
        {!bundled && ui && ui.state !== 'stopped' && (
          <button type="button" disabled={!!pending} onClick={() => run('stop')}>Stop Kafka UI</button>
        )}
        {error && <button type="button" onClick={() => { setError(''); setRevision((n) => n + 1) }}>Check again</button>}
      </div>
      {error ? <p role="alert">{error}</p> : (
        <small role="status">
          {pending === 'start' ? 'Preparing the image and starting Kafka UI…'
            : pending === 'stop' ? 'Stopping Kafka UI…'
            : pending === 'broker' ? 'Starting Kafka…'
            : isStopped(state) ? 'Start the broker to connect.'
            : !healthy ? 'Waiting for a healthy Kafka broker…'
            : !ui ? 'Checking Kafka UI…'
            : ui.state === 'legacy' ? 'Stop and start Kafka UI once to enable writes.'
            : ui.state === 'starting' ? 'Waiting for Kafka UI…'
            : bundled ? 'Kafka and Kafbat run in one container and stop together.'
            : ui.state === 'ready' ? 'Closing the tab leaves Kafka UI running. Stopping Kafka also stops its UI.'
            : 'Uses an available local port and connects to this broker automatically.'}
        </small>
      )}
    </section>
  )
}
