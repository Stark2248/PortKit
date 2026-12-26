export const isDatabase = (service) => ['postgres', 'pgvector', 'oracle', 'sqlserver'].includes(service)
export const isStopped = (state) => state === 'exited' || state === 'created'

export const filters = [
  { label: 'All servers', icon: 'servers', matches: () => true },
  { label: 'Running', icon: 'running', matches: (row) => row.state === 'running' },
  { label: 'Stopped', icon: 'stopped', matches: (row) => isStopped(row.state) },
]

export function filterServers(rows, filter, query, title) {
  const search = query.trim().toLowerCase()
  return rows
    .filter(filter.matches)
    .filter((row) => [title(row), row.project, row.port].join(' ').toLowerCase().includes(search))
}

export function parseEnvironment(text) {
  return Object.fromEntries(
    text
      .split(/\r?\n/)
      .filter((line) => !line.startsWith('#') && line.includes('='))
      .map((line) => {
        const separator = line.indexOf('=')
        return [line.slice(0, separator), line.slice(separator + 1)]
      }),
  )
}

export const canSeed = (service) => ['postgres', 'pgvector', 'mysql', 'mongodb'].includes(service)

export function snapshotsFor(items, row) {
  const mine = items.filter((item) => item.kind === 'snapshot' && item.service === (row.volume || row.service)
    && item.project === row.projectId)
  return mine.sort((a, b) => String(b.created).localeCompare(String(a.created)))
}

// Only projects with several servers need a heading. The original order is kept.
export function groupServers(rows) {
  const groups = new Map()
  for (const row of rows) {
    if (!groups.has(row.dir)) groups.set(row.dir, { dir: row.dir, name: (row.dir || '').split(/[\\/]/).pop(), rows: [] })
    groups.get(row.dir).rows.push(row)
  }
  return [...groups.values()]
}

export function workspaceFor(workspaces, serverId) {
  return (workspaces || []).find((ws) => (ws.serverIds || []).includes(serverId)) || null
}

export function summarizeMetrics(rows, current) {
  if (!current || !rows.length) return null
  let cpu = 0, memory = 0, disk = 0, hasCpu = false, hasMemory = false, hasDisk = false
  for (const row of rows) {
    const point = current[row.id]
    if (!point) continue
    if (point.cpu != null) { cpu += point.cpu; hasCpu = true }
    if (point.memory != null) { memory += point.memory; hasMemory = true }
    if (point.disk != null) { disk += point.disk; hasDisk = true }
  }
  if (!hasCpu && !hasMemory && !hasDisk) return null
  return {
    cpu: hasCpu ? cpu : null,
    memory: hasMemory ? memory : null,
    disk: hasDisk ? disk : null,
  }
}

export function partitionByWorkspace(rows, workspaces) {
  const assigned = new Set()
  const groups = (workspaces || []).map((ws) => {
    const idSet = new Set(ws.serverIds || [])
    const matched = rows.filter((row) => idSet.has(row.id))
    for (const row of matched) assigned.add(row.id)
    return {
      workspaceId: ws.id,
      name: ws.name,
      description: ws.description || '',
      color: ws.color || '#6355d8',
      rows: matched,
    }
  })
  const unassigned = rows.filter((row) => !assigned.has(row.id))
  return { groups, unassigned }
}

// One "NAME=value" per line. Everything after the first "=" belongs to the value.
export function parseVariables(text) {
  const result = {}
  for (const raw of text.split('\n')) {
    const line = raw.replace(/\r$/, '')
    if (!line.trim() || line.trim().startsWith('#')) continue
    const at = line.indexOf('=')
    const key = at < 0 ? '' : line.slice(0, at).trim()
    if (!/^[A-Za-z_][A-Za-z0-9_]*$/.test(key)) throw new Error('Write each variable as NAME=value on its own line.')
    result[key] = line.slice(at + 1)
  }
  return result
}

export const isSecret = (key) => /PASS|SECRET|TOKEN|KEY|CREDENTIAL/i.test(key)
