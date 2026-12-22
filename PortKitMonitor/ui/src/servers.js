export const isDatabase = (service) => ['postgres', 'pgvector', 'oracle', 'sqlserver'].includes(service)

export const filters = [
  { label: 'All servers', icon: 'servers', matches: () => true },
  { label: 'Running', icon: 'running', matches: (row) => row.state === 'running' },
  { label: 'Stopped', icon: 'stopped', matches: (row) => row.state === 'exited' },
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
