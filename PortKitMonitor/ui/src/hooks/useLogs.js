import { useEffect, useState } from 'react'
import { streamLogs } from '../api/logs.js'
import { appendLogs } from '../logs.js'

export function useLogs(id) {
  const [revision, setRevision] = useState(0)
  const [entries, setEntries] = useState([])
  const [state, setState] = useState('connecting')
  const [error, setError] = useState('')
  const [frozen, setFrozen] = useState(null)
  useEffect(() => {
    const controller = new AbortController()
    const { signal } = controller
    let buffer = []
    let sequence = 0
    let timer
    function flush() {
      timer = undefined
      if (!signal.aborted) setEntries(buffer)
    }
    setEntries([])
    setError('')
    setState('connecting')
    setFrozen(null)
    streamLogs(id, signal, ({ state, lines }) => {
      if (signal.aborted) return
      setState(state)
      if (!lines.length) return
      buffer = appendLogs(buffer, lines, sequence)
      sequence += lines.length
      if (!timer) timer = setTimeout(flush, 120)
    }).catch((e) => {
      if (signal.aborted) return
      setState('disconnected')
      setError(e instanceof TypeError ? 'Cannot reach PortKit Monitor. Check the connection and retry.' : e.message)
    })
    return () => {
      controller.abort()
      clearTimeout(timer)
    }
  }, [id, revision])

  return {
    entries: frozen || entries,
    state, error,
    paused: !!frozen,
    pause: () => setFrozen(entries),
    resume: () => setFrozen(null),
    reconnect: () => setRevision((n) => n + 1),
  }
}
