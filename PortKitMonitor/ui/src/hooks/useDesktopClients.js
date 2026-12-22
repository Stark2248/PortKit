import { useState, useEffect } from 'react'
import { download } from '../download.js'
import { pgAdminProfile, getKit, listClients, openClient, changeServer } from '../api/monitor.js'
import { parseEnvironment } from '../servers.js'

export function useDesktopClients({ service, id, port }, onChange) {
  const [apps, setApps] = useState(null),
    [fields, setFields] = useState({})
  const [message, setMessage] = useState(''),
    [problem, setProblem] = useState(''),
    [pending, setPending] = useState(false)
  const [revision, setRevision] = useState(0)
  useEffect(() => {
    let active = true
    setProblem('')
    setApps(null)
    Promise.all([listClients(service), getKit({ service, port: Number(port), framework: 'env' })])
      .then(([detected, env]) => {
        if (!active) return
        setFields(parseEnvironment(env.text))
        setApps(detected)
      })
      .catch((e) => {
        if (active) setProblem(e.message)
      })
    return () => {
      active = false
    }
  }, [id, service, port, revision])
  async function run(client) {
    setMessage('')
    setProblem('')
    setPending(true)
    try {
      if (client === 'profile') {
        const data = await pgAdminProfile(id)
        download({ file: `portkit-${port}.json`, text: JSON.stringify(data, null, 2) })
        setMessage('In pgAdmin, choose Tools → Import/Export Servers to import this profile.')
      } else if (client) setMessage((await openClient(id, client)).message)
      else {
        await changeServer(id, 'start')
        onChange()
      }
    } catch (e) {
      setProblem(e.message)
      onChange()
    } finally {
      setPending(false)
    }
  }
  async function copy(value, name) {
    try {
      await navigator.clipboard.writeText(value)
      setMessage(name + ' copied.')
    } catch {
      setProblem('Clipboard unavailable. Copy from the configuration below.')
    }
  }

  return {
    apps,
    fields,
    message,
    problem,
    pending,
    check: () => setRevision((n) => n + 1),
    open: run,
    start: () => run(),
    copy,
  }
}
