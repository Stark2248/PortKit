import { request } from './http.js'

export const getCatalog = () => request('catalog')
export const resources = () => request('resources')
export const historyFor = (id, minutes) => request('resources/' + encodeURIComponent(id) + '/history?minutes=' + minutes)
export const usageFor = (id, minutes) => request('resources/' + encodeURIComponent(id) + '/usage?minutes=' + minutes)
export const saveAlerts = (id, settings) => request('resources/' + encodeURIComponent(id) + '/alerts', settings)
export const searchImages = (query, officialOnly) => request('images/search', { query, officialOnly })
export const checkUpdates = () => request('updates')
export const uploadUpdate = (file) => request('updates/upload', file)
export const installUpdate = (fingerprint, fromUpload = false) =>
  request('updates/apply', { fingerprint, confirmed: true, fromUpload })
export async function runningVersion() {
  const response = await fetch('/api/updates/version', { cache: 'no-store' })
  if (!response.ok) throw new Error('Waiting for PortKit')
  return response.text()
}
export const listServers = () => request('servers')
export const refreshServers = () => request('refresh', {})
export const startImage = (settings, onProgress) => provision('images/start', settings, onProgress)
export const createServer = (settings, onProgress) => provision('servers', settings, onProgress)
async function provision(path, settings, onProgress) {
  if (!onProgress) return request(path, settings)
  const query = '?operation=' + crypto.randomUUID()
  let active = true
  let timer
  async function poll() {
    try {
      const state = await request('servers/progress' + query)
      if (active && state.stage !== 'idle') onProgress(state)
    } catch {
      // The original POST remains authoritative if a progress check fails.
    }
    if (active) timer = setTimeout(poll, 400)
  }
  timer = setTimeout(poll, 200)
  try {
    return await request(path + query, settings)
  } finally {
    active = false
    clearTimeout(timer)
  }
}
export const getKit = (settings) => request('kit', settings)
export const listClients = (service) => request('clients?service=' + encodeURIComponent(service))
export const exitMonitor = () => request('monitor/exit', { confirmed: true })

const serverPath = (id) => 'servers/' + encodeURIComponent(id)
export const listResources = (id) => request(serverPath(id) + '/localstack/resources', {})
export const kafkaUiStatus = (id) => request(serverPath(id) + '/kafka-ui')
export const startKafkaUi = (id) => request(serverPath(id) + '/kafka-ui/start', {})
export const stopKafkaUi = (id) => request(serverPath(id) + '/kafka-ui/stop', {})
export const changeServer = (id, action) =>
  request(serverPath(id) + '/' + encodeURIComponent(action), {})
export const dropServer = (id, confirmation) => request(serverPath(id) + '/drop', confirmation)
export const setAutoStop = (id, minutes) => request(serverPath(id) + '/auto-stop', { minutes })
export const createSnapshot = (id, name) => request(serverPath(id) + '/snapshots', { name })
export const restoreSnapshot = (id, snapshot, typedPort, keepCurrent = true) =>
  request(serverPath(id) + '/restore', { confirmed: true, snapshot, typedPort, keepCurrent })
export const resetData = (id, typedPort, keepCurrent = true) =>
  request(serverPath(id) + '/reset', { confirmed: true, typedPort, keepCurrent })
export const exportData = (id) => request(serverPath(id) + '/export', {})
export const importData = (id, file, typedPort, keepCurrent = true) =>
  request(serverPath(id) + '/import?' + new URLSearchParams({ confirmed: true, typedPort, keepCurrent }), file)
export const seedServer = (id, file) => request(serverPath(id) + '/seed', file)
export const listVolumes = () => request('volumes')
export const recreateVolume = (name) => request('volumes/' + encodeURIComponent(name) + '/recreate', {})
export const deleteVolume = (name, typedName) =>
  request('volumes/' + encodeURIComponent(name) + '/delete', { confirmed: true, typedName })
export const getProjectKit = (dir, framework) => request('kit/project', { dir, framework })
export const listWorkspaces = () => request('workspaces')
export const createWorkspace = (workspace) => request('workspaces', workspace)
export const updateWorkspace = (id, workspace) => request('workspaces/' + encodeURIComponent(id), workspace)
export const deleteWorkspace = (id) => request('workspaces/' + encodeURIComponent(id) + '/delete', {})
export const assignWorkspace = (serverId, workspaceId, remove = false) =>
  request('workspaces/assign', { serverId, workspaceId: workspaceId || null, ...(remove && { remove }) })
export const changeWorkspace = (id, action, serverIds) =>
  request('workspaces/' + encodeURIComponent(id) + '/lifecycle', { action, serverIds })
export const getWorkspaceKit = (id, framework) => request('workspaces/' + encodeURIComponent(id) + '/kit', { framework })
export const openClient = (id, client) =>
  request(serverPath(id) + '/open/' + encodeURIComponent(client), {})
export const pgAdminProfile = (id) => request(serverPath(id) + '/pgadmin-profile', {})
