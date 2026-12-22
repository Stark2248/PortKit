import { useState } from 'react'
import { exitMonitor } from '../api/monitor.js'

export function useMonitorExit(onExit) {
  const [pending, setPending] = useState(false)
  const [error, setError] = useState('')

  async function exit() {
    setPending(true)
    setError('')
    try {
      await exitMonitor()
      onExit()
    } catch {
      setPending(false)
      setError('Could not confirm shutdown. Refresh the page to check the monitor.')
    }
  }

  return { pending, error, exit }
}
