import React, { useState } from 'react'
import { isStopped } from '../servers.js'
import { changeServer, listResources } from '../api/monitor.js'

export const serviceHints = {
  mongodb: 'Mongo Express runs alongside MongoDB. Sign in with app / LocalDev42.',
  mysql: 'phpMyAdmin runs alongside MySQL. Sign in with app / LocalDev42 to manage the app database.',
  rabbitmq: 'The host port is for AMQP. Open RabbitMQ Management with app / LocalDev42.',
  elasticsearch: 'Elasticsearch and Kibana run together. Allow several minutes for startup. Security is disabled for this local development cluster.',
  minio: 'Use this port for the S3 API. Sign in to the MinIO Console with portkit / PortKitLocal42.',
  keycloak: 'Development mode. Sign in with admin / LocalDev42. The kit targets the master realm.',
  mailpit: 'Use the host port for SMTP. Open the Mailpit inbox to view captured test messages.',
  localstack: 'LocalStack Community 4.14.0 emulates S3, SQS, SNS and DynamoDB. Use test credentials and us-east-1.',
  sqlserver: 'SQL Server 2022 Developer requires Linux containers on an x86-64 engine. The kit connects to master.',
  prometheus: 'Explore metrics and run PromQL queries in the Prometheus console.',
  grafana: 'Sign in with admin / LocalDev42. Add your data sources from the Grafana console.',
}

export default function ServiceConsole({ server, onChange }) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')
  const [resources, setResources] = useState(null)
  const { id, service, consoleName, consoleUrl, state, health } = server
  const ready = state === 'running' && health === 'healthy'
  async function run(action) {
    setPending(true)
    setError('')
    try {
      if (action === 'resources') setResources(await listResources(id))
      else {
        await changeServer(id, 'start')
        onChange()
      }
    } catch (e) {
      setError(e.message)
    } finally {
      setPending(false)
    }
  }
  return (
    <section className="desktop">
      <strong>{service === 'localstack' ? 'AWS resources · us-east-1' : consoleName}</strong>
      <p>{serviceHints[service]}</p>
      <div className="client-actions">
        {isStopped(state) ? (
          <button disabled={pending} onClick={() => run('start')}>Start server</button>
        ) : !ready ? (
          <small role="status">{health === 'unhealthy' ? 'Check the server logs.' : 'Waiting for server health…'}</small>
        ) : consoleUrl ? (
          <a href={consoleUrl} target="_blank" rel="noopener noreferrer">Open {consoleName} ↗</a>
        ) : <small>Console unavailable. Restart this server to retry.</small>}
        {ready && service === 'localstack' && (
          <button disabled={pending} onClick={() => run('resources')}>
            {pending ? 'Loading…' : resources ? 'Refresh resources' : 'List resources'}
          </button>
        )}
      </div>
      {ready && resources && Object.entries(resources).map(([key, values]) => (
        <details key={key}><summary>{key} ({values.length})</summary>
          {values.map((value) => <small key={value}>{value}</small>)}
        </details>
      ))}
      {error && <p role="alert">{error}</p>}
      {ready && consoleUrl && <small>{consoleUrl}</small>}
    </section>
  )
}
