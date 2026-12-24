import { useEffect, useRef, useState } from 'react'
import { getKit, createServer } from '../api/monitor.js'

export function useServerSetup({ catalog, row, rows, onChange }) {
  const [service, setService] = useState(row?.service || catalog.services[0].id)
  const [version, setVersion] = useState(row?.version || '')
  const [port, setPort] = useState(row?.port ?? '')
  const [framework, setFramework] = useState('spring-boot')
  const [kit, setKit] = useState(null),
    [busy, setBusy] = useState(false)
  const [error, setError] = useState(''),
    [created, setCreated] = useState(false)
  const existing = !!row || created
  const [progress, setProgress] = useState(null)
  const [accepted, setAccepted] = useState(false)
  const live = rows?.find((r) =>
    row ? r.id === row.id : r.service === service && Number(r.port) === Number(port),
  )
  const spring = framework.startsWith('spring-boot')
  const request = { service: version ? service + '@' + version : service, port: port === '' ? null : Number(port), framework }
  const startedWith = useRef(null)
  useEffect(() => {
    if (startedWith.current === framework) return
    startedWith.current = null
    let active = true
    setKit(null)
    setError('')
    const timer = setTimeout(
      () =>
        getKit(request)
          .then((k) => {
            if (active) setKit(k)
          })
          .catch((e) => {
            if (active) setError(e.message)
          }),
      180,
    )
    return () => {
      active = false
      clearTimeout(timer)
    }
  }, [service, version, port, framework])
  async function create(e) {
    e.preventDefault()
    setBusy(true)
    setProgress(null)
    setError('')
    try {
      const settings = service === 'sqlserver' ? { ...request, acceptSqlServerEula: accepted } : request
      const result = await createServer(settings, setProgress)
      startedWith.current = framework
      setPort(result.port ?? port)
      setKit(result)
      setCreated(true)
      onChange()
    } catch (e) {
      setError(e.message)
      onChange()
    } finally {
      setBusy(false)
    }
  }

  function chooseService(id) {
    setAccepted(false)
    setService(id)
    setVersion('')
    setPort('')
  }
  return {
    accepted, setAccepted,
    service,
    chooseService,
    version,
    setVersion,
    port,
    setPort,
    framework,
    setFramework,
    kit,
    busy,
    progress,
    error,
    created,
    existing,
    live,
    spring,
    create,
  }
}
