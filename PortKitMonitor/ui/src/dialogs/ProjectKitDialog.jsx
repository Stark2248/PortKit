import React, { useEffect, useState } from 'react'
import Dialog from '../components/Dialog'
import ConnectionKit from '../components/ConnectionKit'
import { getProjectKit, getWorkspaceKit } from '../api/monitor.js'

export default function ProjectKitDialog({ group, frameworks, close }) {
  const [framework, setFramework] = useState('env')
  const [kit, setKit] = useState(null)
  const [error, setError] = useState('')
  const target = group.workspaceId || group.dir
  useEffect(() => {
    let active = true
    setKit(null)
    setError('')
    const load = group.workspaceId
      ? getWorkspaceKit(group.workspaceId, framework)
      : getProjectKit(group.dir, framework)
    load
      .then((result) => active && setKit(result))
      .catch((e) => active && setError(e.message))
    return () => { active = false }
  }, [group.workspaceId, group.dir, target, framework])
  return (
    <Dialog aria-labelledby="project-kit-title" close={close}>
      <h2 id="project-kit-title">{group.name} · connection kit</h2>
      <div className="formrow">
        <label>Framework
          <select value={framework} onChange={(e) => setFramework(e.target.value)}>
            {Object.entries(frameworks).map(([id, name]) => <option key={id} value={id}>{name}</option>)}
          </select>
        </label>
      </div>
      {error && <p role="alert">{error}</p>}
      {kit && <ConnectionKit key={kit.text} kit={kit} />}
      <div className="footer"><button className="primary" onClick={close}>Done</button></div>
    </Dialog>
  )
}
