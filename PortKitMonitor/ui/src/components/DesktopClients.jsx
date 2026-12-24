import React from 'react'
import { isStopped } from '../servers.js'
import { useDesktopClients } from '../hooks/useDesktopClients.js'

export default function DesktopClients({ server, onChange }) {
  const oracle = server.service === 'oracle'
  const sqlServer = server.service === 'sqlserver'
  const { apps, fields, message, problem, pending, check, open, start, copy } = useDesktopClients(
    server,
    onChange,
  )
  const ready = server.state === 'running' && server.health === 'healthy'
  return (
    <section className="desktop">
      <div className="line">
        <strong>Database apps</strong>
        <button type="button" disabled={pending} onClick={check}>
          Check again
        </button>
      </div>
      {!apps && !problem && <small>Checking installed apps…</small>}
      {apps && (
        <>
          {oracle && (
            <small>
              Basic connection · Service name {fields.ORACLE_SERVICE} · {fields.ORACLE_HOST}:
              {fields.ORACLE_PORT}
            </small>
          )}
          {Object.keys(apps).length === 0 ? (
            <p>
              Install {sqlServer ? '' : oracle ? 'Oracle SQL Developer, ' : 'pgAdmin 4, '}DBeaver or DbVisualizer in a
              standard location, then check again.
            </p>
          ) : (
            <>
              <small>Detected · {Object.values(apps).join(', ')}</small>
              <div className="client-actions">
                {Object.entries(apps).map(([key, name]) => (
                  <button
                    key={key}
                    type="button"
                    className="primary"
                    disabled={!ready || pending}
                    onClick={() => open(key)}
                  >
                    Open in {name}
                  </button>
                ))}
              </div>

              {isStopped(server.state) ? (
                <button type="button" disabled={pending} onClick={start}>
                  Start server to connect
                </button>
              ) : (
                !ready && <small>Waiting for the server to be healthy.</small>
              )}
            </>
          )}
          {!sqlServer && !apps.sqldeveloper && (
            <small>
              SQL Developer not detected. For a ZIP install, set SQLDEVELOPER_HOME to the installation
              folder or macOS app bundle and restart PortKit.
            </small>
          )}
          {apps.sqldeveloper && !oracle && (
            <small>SQL Developer requires a PostgreSQL JDBC driver for this connection.</small>
          )}
          <div className="client-actions">
            {!sqlServer && !oracle && (
              <button type="button" disabled={!ready || pending} onClick={() => open('profile')}>
                Download pgAdmin profile
              </button>
            )}
            <small>User · {fields.MSSQL_USER || fields.ORACLE_USER || fields.PGUSER}</small>
            <button
              type="button"
              onClick={() => copy(fields.MSSQL_PASSWORD || fields.ORACLE_PASSWORD || fields.PGPASSWORD, 'Password')}
            >
              Copy password
            </button>
            <button type="button" onClick={() => copy(fields.JDBC_DATABASE_URL, 'JDBC URL')}>
              Copy JDBC URL
            </button>
          </div>
        </>
      )}
      {pending && <small role="status">Preparing connection…</small>}
      {message && <p role="status">{message}</p>}
      {problem && <p role="alert">{problem}</p>}
    </section>
  )
}
