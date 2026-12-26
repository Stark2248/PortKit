import { useState, useEffect, useRef, useCallback } from 'react'
import {
  getCatalog,
  runningVersion,
  listServers,
  refreshServers,
  changeServer,
  changeWorkspace,
  dropServer,
  setAutoStop,
} from '../api/monitor.js'

export function useServers() {
  const [catalog, setCatalog] = useState()
  const [version, setVersion] = useState('')
  const [rows, setRows] = useState(null)
  const [busy, setBusy] = useState('')
  const [error, setError] = useState('')
  const [offline, setOffline] = useState('')
  const [notice, setNotice] = useState('')
  const sequence = useRef(0)
  const catalogCache = useRef(null)

  const load = useCallback(async (force = false) => {
    const version = ++sequence.current
    try {
      const [data, options] = await Promise.all([
        force ? refreshServers() : listServers(),
        catalogCache.current || getCatalog(),
      ])
      if (version !== sequence.current) return
      catalogCache.current = options
      setCatalog(options)
      setRows(data)
      setOffline('')
    } catch (e) {
      if (version === sequence.current)
        setOffline(e instanceof TypeError || e instanceof SyntaxError
          ? 'Cannot reach PortKit Monitor. Start the monitor and refresh.'
          : e.message)
    }
  }, [])

  useEffect(() => {
    runningVersion().then(setVersion).catch(() => setVersion(''))
    load()
    const timer = setInterval(() => load(), 6000)
    return () => {
      sequence.current++
      clearInterval(timer)
    }
  }, [load])

  async function perform(row, action, body) {
    setNotice('')
    setError('')
    setBusy(action === 'restart' ? 'restart:' + row.id : row?.id || 'refresh')
    try {
      if (!row) return await load(true)
      const data =
        action === 'drop' ? await dropServer(row.id, body)
          : action === 'auto-stop' ? await setAutoStop(row.id, body) : await changeServer(row.id, action)
      sequence.current++
      setRows(data)
      setOffline('')
      if (action === 'restart') {
        const updated = data.find((server) => server.id === row.id)
        if (updated?.state === 'running')
          setNotice('Restarted ' + row.project + ' on port ' + row.port + '.')
        else setError('The server did not stay running after restart. Check Logs for details.')
      }
      if (action === 'drop')
        setNotice(
          'Dropped ' +
            row.project +
            ' on port ' +
            row.port +
            '. ' +
            (row.service === 'custom' && !row.volume ? 'Container removed.' : body.deleteData ? 'Data deleted.' : 'Data kept in Docker.'),
        )
    } catch (e) {
      setError(e.message)
      await load(true)
    } finally {
      setBusy('')
    }
  }

  // One at a time: databases start faster without competing for the same disk and CPU.
  async function performAll(rows, action, workspaceId, reloadWorkspaces) {
    setNotice('')
    setError('')
    setBusy('project')
    if (workspaceId) {
      try {
        const result = await changeWorkspace(workspaceId, action, rows.map(row => row.id))
        const names = ids => rows.filter(r => ids.includes(r.id)).map(r => r.service + ' :' + r.port).join(', ')
        if (result.keptRunning.length)
          setNotice('Kept running for other workspaces: ' + names(result.keptRunning))
        if (result.failed.length) setError('Could not ' + action + ' ' + names(result.failed) + '. Check server status and logs.')
      } catch (e) {
        setError(e.message)
      } finally {
        await Promise.all([load(true), reloadWorkspaces()])
        setBusy('')
      }
      return
    }
    const failed = []
    for (const row of rows) {
      try {
        const data = await changeServer(row.id, action)
        sequence.current++
        setRows(data)
      } catch (e) {
        failed.push(row.service + ' on port ' + row.port + ': ' + e.message)
      }
    }
    if (failed.length) {
      setError(failed.join(' '))
      await load(true)
    }
    setBusy('')
  }

  return {
    performAll,
    catalog,
    version,
    rows,
    busy,
    error,
    offline,
    notice,
    dismiss: () => setNotice(''),
    perform,
    refresh: () => load(true),
  }
}
