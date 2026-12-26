import test from 'node:test'
import assert from 'node:assert/strict'
import * as api from '../src/api/monitor.js'
import {
  filters,
  filterServers,
  groupServers,
  isSecret,
  parseEnvironment,
  parseVariables,
  partitionByWorkspace,
  snapshotsFor,
  summarizeMetrics,
} from '../src/servers.js'

test('progress belongs to one creation request and stops when it finishes', async (t) => {
  const paths = []
  const updates = []
  let finish
  t.mock.method(globalThis, 'fetch', async (path, options) => {
    paths.push(path)
    if (options.method === 'POST') return new Promise((resolve) => { finish = resolve })
    return Response.json({ stage: 'pull', registry: 'ghcr.io', bytes: 50 })
  })
  const result = await api.createServer({ service: 'oracle' }, (event) => {
    updates.push(event)
    finish(Response.json({ file: 'kit' }))
  })
  assert.equal(result.file, 'kit')
  assert.equal(updates[0].bytes, 50)
  assert.match(paths[0], /^\/api\/servers\?operation=[a-f0-9-]+$/)
  assert.equal(paths[1], paths[0].replace('servers?', 'servers/progress?'))
  await new Promise((resolve) => setTimeout(resolve, 450))
  assert.equal(paths.length, 2)
})

test('LocalStack lists resources for the selected server', async (t) => {
  const calls = capture(t)
  await api.listResources('aws/1')
  assert.equal(calls[0].path, '/api/servers/aws%2F1/localstack/resources')
  assert.equal(calls[0].method, 'POST')
  assert.equal(calls[0].headers['X-PortKit'], 'monitor')
})

test('Kafka UI requests are scoped to the selected broker', async (t) => {
  const calls = capture(t)
  await api.kafkaUiStatus('broker/1')
  await api.startKafkaUi('broker/1')
  await api.stopKafkaUi('broker/1')
  assert.deepEqual(calls.map((c) => c.path), [
    '/api/servers/broker%2F1/kafka-ui',
    '/api/servers/broker%2F1/kafka-ui/start',
    '/api/servers/broker%2F1/kafka-ui/stop',
  ])
  for (const c of calls.slice(1)) assert.equal(c.headers['X-PortKit'], 'monitor')
})

test('registry search uses a separate read-only operation', async (t) => {
  const calls = capture(t)
  await api.searchImages('postgres', true)
  assert.equal(calls.length, 1)
  assert.equal(calls[0].path, '/api/images/search')
  assert.deepEqual(JSON.parse(calls[0].body), { query: 'postgres', officialOnly: true })
})

test('custom start sends the selected image and optional host port to the backend', async (t) => {
  const calls = capture(t)
  const input = { repository: 'nginx', tag: 'alpine', containerPort: 80, port: null, confirmed: true }
  await api.startImage(input, () => {})
  assert.match(calls[0].path, /^\/api\/images\/start\?operation=/)
  assert.equal(calls[0].headers['X-PortKit'], 'monitor')
  assert.deepEqual(JSON.parse(calls[0].body), input)
})

test('metrics collection reads snapshots and saves an explicit scope', async (t) => {
  const calls = capture(t)
  await api.resources()
  await api.historyFor('abc', 15)
  const settings = { seconds: 30, limits: { memory: { critical: 2048 } } }
  await api.saveAlerts('all', settings)
  assert.deepEqual(calls.map(c => c.path), ['/api/resources', '/api/resources/abc/history?minutes=15', '/api/resources/all/alerts'])
  assert.equal(calls[2].headers['X-PortKit'], 'monitor')
  assert.deepEqual(JSON.parse(calls[2].body), settings)
})

function capture(t, status = 200) {
  const calls = []
  t.mock.method(globalThis, 'fetch', async (path, options) => {
    calls.push({ path, ...options })
    return Response.json(status === 200 ? { ok: true } : { error: 'Port unavailable' }, { status })
  })
  return calls
}

test('catalog, server and desktop client discovery are read-only', async (t) => {
  const calls = capture(t)
  await api.getCatalog()
  await api.checkUpdates()
  await api.listServers()
  await api.listClients('postgres')
  assert.deepEqual(calls, [
    { path: '/api/catalog' },
    { path: '/api/updates' },
    { path: '/api/servers' },
    { path: '/api/clients?service=postgres' },
  ])
})

test('writes preserve monitor headers, paths and confirmation payloads', async (t) => {
  const calls = capture(t)
  const settings = { service: 'oracle', port: 1521, framework: 'spring-boot-yml' }
  const confirmation = { confirmed: true, deleteData: true, port: '1521', typedPort: '1521' }
  await api.getKit(settings)
  await api.createServer(settings)
  await api.refreshServers()
  await api.changeServer('id', 'start')
  await api.changeServer('id', 'restart')
  await api.openClient('id', 'sqldeveloper')
  await api.pgAdminProfile('id')
  await api.dropServer('id', confirmation)
  await api.exitMonitor()
  await api.installUpdate('signature')
  for (const call of calls) {
    assert.equal(call.method, 'POST')
    assert.equal(call.headers['X-PortKit'], 'monitor')
    assert.equal(call.headers['Content-Type'], 'application/json')
  }
  assert.deepEqual(
    calls.map((c) => [c.path, JSON.parse(c.body)]),
    [
      ['/api/kit', settings],
      ['/api/servers', settings],
      ['/api/refresh', {}],
      ['/api/servers/id/start', {}],
      ['/api/servers/id/restart', {}],
      ['/api/servers/id/open/sqldeveloper', {}],
      ['/api/servers/id/pgadmin-profile', {}],
      ['/api/servers/id/drop', confirmation],
      ['/api/monitor/exit', { confirmed: true }],
      ['/api/updates/apply', { fingerprint: 'signature', confirmed: true, fromUpload: false }],
    ],
  )
})

test('upload sends the original bytes and installation separately confirms the preview', async (t) => {
  const calls = capture(t)
  const file = new Blob(['signed bytes'])
  await api.uploadUpdate(file)
  assert.equal(calls.length, 1)
  assert.equal(calls[0].path, '/api/updates/upload')
  assert.equal(calls[0].headers['Content-Type'], 'application/octet-stream')
  assert.equal(calls[0].headers['X-PortKit'], 'monitor')
  assert.equal(calls[0].body, file)
  await api.installUpdate('reviewed', true)
  assert.deepEqual(JSON.parse(calls[1].body), { fingerprint: 'reviewed', confirmed: true, fromUpload: true })
})

test('backend messages reach the UI', async (t) => {
  capture(t, 409)
  await assert.rejects(api.createServer({}), /Port unavailable/)
})

test('filters combine state, service, project and port searches', () => {
  const rows = [
    { service: 'postgres', project: 'Demo', state: 'running', port: '15432' },
    { service: 'redis', project: 'demo', state: 'exited', port: '6379' },
    { service: 'kafka', project: 'demo', state: 'created', port: '19092' },
  ]
  const search = (index, term) => filterServers(rows, filters[index], term, (r) => r.service)
  assert.deepEqual(search(0, ' DEMO '), rows)
  assert.deepEqual(search(1, 'POSTGRES'), [rows[0]])
  assert.deepEqual(search(2, '6379'), [rows[1]])
  assert.deepEqual(search(2, '19092'), [rows[2]])
  assert.deepEqual(search(2, '15432'), [])
})

test('connection settings keep embedded equals signs and ignore comments', () => {
  assert.deepEqual(parseEnvironment('# example=value\r\nPGUSER=app\r\nPGPASSWORD=x=y\n'), {
    PGUSER: 'app',
    PGPASSWORD: 'x=y',
  })
})

test('data actions send the typed confirmation to one server or volume', async (t) => {
  const calls = capture(t)
  const file = new Blob(['select 1;'])
  await api.createSnapshot('a/1', 'before')
  await api.restoreSnapshot('a', 'before', '5432')
  await api.resetData('a', '5432', false)
  await api.setAutoStop('a', 240)
  await api.recreateVolume('portkit-x_postgres')
  await api.deleteVolume('portkit-x_postgres', 'postgres')
  await api.getProjectKit('/demo', 'go')
  await api.seedServer('a', file)
  await api.listVolumes()
  await api.exportData('a')
  await api.importData('a', file, '5432')
  assert.equal(calls[9].path, '/api/servers/a/export')
  assert.equal(calls[10].path, '/api/servers/a/import?confirmed=true&typedPort=5432&keepCurrent=true')
  assert.equal(calls[10].body, file)
  assert.equal(calls[10].headers['X-PortKit'], 'monitor')
  const seed = calls[7]
  assert.equal(seed.path, '/api/servers/a/seed')
  assert.equal(seed.body, file)
  assert.equal(calls[8].method, undefined)
  for (const call of calls.slice(0, 8)) assert.equal(call.headers['X-PortKit'], 'monitor')
  assert.deepEqual(calls.slice(0, 7).map((c) => [c.path, JSON.parse(c.body)]), [
    ['/api/servers/a%2F1/snapshots', { name: 'before' }],
    ['/api/servers/a/restore', { confirmed: true, snapshot: 'before', typedPort: '5432', keepCurrent: true }],
    ['/api/servers/a/reset', { confirmed: true, typedPort: '5432', keepCurrent: false }],
    ['/api/servers/a/auto-stop', { minutes: 240 }],
    ['/api/volumes/portkit-x_postgres/recreate', {}],
    ['/api/volumes/portkit-x_postgres/delete', { confirmed: true, typedName: 'postgres' }],
    ['/api/kit/project', { dir: '/demo', framework: 'go' }],
  ])
})

test('servers group by project folder and snapshots match one server', () => {
  const rows = [{ id: 1, dir: '/a/shop' }, { id: 2, dir: 'C:\\b\\shop' }, { id: 3, dir: '/a/shop' }]
  assert.deepEqual(groupServers(rows).map((g) => [g.name, g.rows.map((r) => r.id)]), [['shop', [1, 3]], ['shop', [2]]])
  const items = [
    { kind: 'snapshot', service: 'postgres', project: 'p1', created: '1', label: 'old' },
    { kind: 'snapshot', service: 'postgres', project: 'p1', created: '2', label: 'new' },
    { kind: 'snapshot', service: 'postgres-17', project: 'p1', label: 'other version' },
    { kind: 'snapshot', service: 'postgres', project: 'p2', label: 'other project' },
    { kind: 'saved', service: 'postgres', project: 'p1' },
  ]
  assert.deepEqual(snapshotsFor(items, { service: 'postgres', projectId: 'p1' }).map((i) => i.label), ['new', 'old'])
})

test('custom image variables keep the whole value and reject other text', () => {
  assert.deepEqual(parseVariables('# note\nA=1\r\n\nURL=http://x/?a=b '), { A: '1', URL: 'http://x/?a=b ' })
  assert.throws(() => parseVariables('no value'))
  assert.ok(isSecret('DB_PASSWORD') && isSecret('api_token') && !isSecret('REGION'))
})

test('workspace API helpers send expected paths, headers and payloads', async (t) => {
  const calls = capture(t)
  await api.listWorkspaces()
  await api.createWorkspace({ name: 'Microbase Project', description: 'Events', color: '#2563eb' })
  await api.updateWorkspace('ws/1', { name: 'Microbase', description: '', color: '#059669' })
  await api.assignWorkspace('kafka-1', 'ws/1')
  await api.assignWorkspace('kafka-1', 'ws/1', true)
  await api.changeWorkspace('ws/1', 'stop', ['kafka-1'])
  await api.assignWorkspace('kafka-1', null)
  await api.getWorkspaceKit('ws/1', 'spring-boot-yml')
  await api.deleteWorkspace('ws/1')
  assert.equal(calls[0].path, '/api/workspaces')
  assert.equal(calls[0].method, undefined)
  for (const call of calls.slice(1)) {
    assert.equal(call.method, 'POST')
    assert.equal(call.headers['X-PortKit'], 'monitor')
  }
  assert.deepEqual(calls.slice(1).map((c) => [c.path, JSON.parse(c.body)]), [
    ['/api/workspaces', { name: 'Microbase Project', description: 'Events', color: '#2563eb' }],
    ['/api/workspaces/ws%2F1', { name: 'Microbase', description: '', color: '#059669' }],
    ['/api/workspaces/assign', { serverId: 'kafka-1', workspaceId: 'ws/1' }],
    ['/api/workspaces/assign', { serverId: 'kafka-1', workspaceId: 'ws/1', remove: true }],
    ['/api/workspaces/ws%2F1/lifecycle', { action: 'stop', serverIds: ['kafka-1'] }],
    ['/api/workspaces/assign', { serverId: 'kafka-1', workspaceId: null }],
    ['/api/workspaces/ws%2F1/kit', { framework: 'spring-boot-yml' }],
    ['/api/workspaces/ws%2F1/delete', {}],
  ])
})

test('partitionByWorkspace and summarizeMetrics group servers and aggregate resources', () => {
  const rows = [
    { id: 'kafka-1', service: 'kafka' },
    { id: 'pg-1', service: 'postgres' },
    { id: 'redis-1', service: 'redis' },
  ]
  const workspaces = [
    { id: 'w1', name: 'Microbase Project', description: 'Core', color: '#2563eb', serverIds: ['kafka-1', 'pg-1'] },
    { id: 'w2', name: 'Empty', description: '', color: '#059669', serverIds: [] },
    { id: 'w3', name: 'Consumer', serverIds: ['kafka-1'] },
  ]
  const { groups, unassigned } = partitionByWorkspace(rows, workspaces)
  assert.deepEqual(groups.map((g) => [g.name, g.rows.map((r) => r.id)]), [
    ['Microbase Project', ['kafka-1', 'pg-1']],
    ['Empty', []],
    ['Consumer', ['kafka-1']],
  ])
  assert.deepEqual(unassigned.map((r) => r.id), ['redis-1'])
  assert.deepEqual(summarizeMetrics(groups[0].rows, {
    'kafka-1': { cpu: 12.5, memory: 512, disk: 100 },
    'pg-1': { cpu: 2.5, memory: 256, disk: 50 },
  }), { cpu: 15, memory: 768, disk: 150 })
  assert.equal(summarizeMetrics(groups[1].rows, {}), null)
})
