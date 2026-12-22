import React from 'react'
import Icon from './Icon'
export default function Header({ platform, version, busy, onExit, onUpdates }) {
  return (
    <header>
      <nav>
        <div className="brand">
          <span>
            <Icon name="logo" />
          </span>
          PortKit
          {version && <small className="version">v{version}</small>}
        </div>
        <div className="line">
          <span className="host">
            <Icon name="servers" />
            {platform || 'Localhost'} · 127.0.0.1
          </span>
          <button className="updates" disabled={!!busy} onClick={onUpdates}>
            Updates
          </button>
          <button className="exit" disabled={!!busy} onClick={onExit}>
            <Icon name="power" />
            Exit Monitor
          </button>
        </div>
      </nav>
    </header>
  )
}
