import React, { useEffect, useState } from 'react'
import Dialog from '../components/Dialog'
import ConnectionKit from '../components/ConnectionKit'
import { getProjectKit } from '../api/monitor.js'

export default function ProjectKitDialog({ group, frameworks, close }) {
  const [framework, setFramework] = useState('env')
  const [kit, setKit] = useState(null)
  const [error, setError] = useState('')
  useEffect(() => {
    let active = true
    setKit(null)
    setError('')
    getProjectKit(group.dir, framework)
      .then((result) => active && setKit(result))
      .catch((e) => active && setError(e.message))
    return () => { active = false }
  }, [group.dir, framework])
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
