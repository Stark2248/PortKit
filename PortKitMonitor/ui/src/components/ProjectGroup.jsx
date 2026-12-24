import React, { useState } from 'react'
import Icon from './Icon'
import { isStopped } from '../servers.js'

export default function ProjectGroup({ group, busy, offline, onAll, onKit, children }) {
  const [open, setOpen] = useState(true)
  const { rows, name } = group
  const running = rows.filter((row) => row.state === 'running')
  const stopped = rows.filter((row) => isStopped(row.state))
  return (
    <div className="project-group" role="group" aria-label={'Project ' + name}>
      <div className="line project-head">
        <button className="project-name" aria-expanded={open} title={group.dir} onClick={() => setOpen(!open)}>
          <span aria-hidden="true">{open ? '▾' : '▸'}</span>
          <strong>{name}</strong>
          <small>{running.length} of {rows.length} running</small>
        </button>
        <div className="line">
          <button disabled={!!busy} onClick={onKit}><Icon name="code" />Connection kit</button>
          <button disabled={!!busy || !!offline || !stopped.length} onClick={() => onAll(stopped, 'start')}>
            <Icon name="start" />Start all
          </button>
          <button className="stop" disabled={!!busy || !!offline || !running.length} onClick={() => {
            if (confirm('Stop ' + running.length + ' servers in ' + name + '? Connected clients will disconnect.')) onAll(running, 'stop')
          }}><Icon name="stop" />Stop all</button>
        </div>
      </div>
      {open && children}
    </div>
  )
}
