export async function streamLogs(id, signal, onBatch) {
  const response = await fetch('/api/servers/' + encodeURIComponent(id) + '/logs', {
    method: 'POST',
    headers: { 'X-PortKit': 'monitor', 'Content-Type': 'application/json' },
    body: '{}',
    signal,
  })
  if (!response.ok) {
    const data = await response.json().catch(() => ({}))
    throw new Error(data.error || 'Could not open logs. Refresh the dashboard and try again.')
  }
  const reader = response.body.getReader()
  const decoder = new TextDecoder()
  let pending = ''
  let state
  try {
    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      pending += decoder.decode(value, { stream: true })
      const records = pending.split('\n')
      pending = records.pop()
      for (const record of records) {
        if (!record) continue
        const batch = JSON.parse(record)
        if (batch.error) throw new Error(batch.error)
        state = batch.state
        onBatch(batch)
      }
    }
    if (pending || !['history', 'ended'].includes(state)) throw new Error('Log stream disconnected.')
  } finally {
    await reader.cancel().catch(() => {})
  }
}
