import React from 'react'
import Icon from './Icon'
export default function ClosedMonitor({ launcher }) {
  return (
    <main>
      <section className="exited">
        <Icon name="power" />
        <h1>PortKit Monitor closed</h1>
        <p>You can close this tab. Your Docker servers are unchanged.</p>
        <p>
          To restart, open <strong>{launcher}</strong>.
        </p>
        <button className="primary" onClick={() => window.location.reload()}>
          Reconnect after restart
        </button>
      </section>
    </main>
  )
}
