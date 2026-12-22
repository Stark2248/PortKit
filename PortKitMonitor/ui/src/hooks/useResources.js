import { useEffect, useRef, useState } from 'react'
import { resources, saveAlerts } from '../api/monitor.js'
import { describe, eventKey } from '../metrics.js'

export function useResources(version) {
  const [data, setData] = useState(null)
  const [notify, setNotify] = useState(false)
  const previous = useRef(null)
  const generation = useRef(0)
  useEffect(() => {
    let timer, closed = false
    async function load() {
      const sequence = ++generation.current
      try {
        const result = await resources()
        if (!closed && sequence === generation.current) setData(result)
      } catch {
        if (!closed && sequence === generation.current) setData({ error: 'Resource monitor unavailable. Retrying…' })
      } finally {
        if (!closed) timer = setTimeout(load, 5000)
      }
    }
    load()
    return () => { closed = true; clearTimeout(timer) }
  }, [version])
  useEffect(() => {
    if (!data?.events) return
    if (notify && previous.current && typeof Notification !== 'undefined' && Notification.permission === 'granted') {
      for (const event of data.events.slice().reverse()) {
        if (!previous.current.has(eventKey(event)) && ['warning', 'critical', 'resolved'].includes(event.level)) {
          try { new Notification('PortKit · ' + event.level, { body: describe(event), tag: event.id + event.metric }) }
          catch { setNotify(false) }
        }
      }
    }
    previous.current = new Set(data.events.map(eventKey))
  }, [data, notify])
  async function save(id, config) {
    const updated = await saveAlerts(id, config)
    generation.current++
    setData(updated)
  }
  return { data, save, notify, setNotify }
}
