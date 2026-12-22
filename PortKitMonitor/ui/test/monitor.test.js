import test from 'node:test'
import assert from 'node:assert/strict'
import * as api from '../src/api/monitor.js'
import { filters, filterServers, parseEnvironment } from '../src/servers.js'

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
  ]
  const search = (index, term) => filterServers(rows, filters[index], term, (r) => r.service)
  assert.deepEqual(search(0, ' DEMO '), rows)
  assert.deepEqual(search(1, 'POSTGRES'), [rows[0]])
  assert.deepEqual(search(2, '6379'), [rows[1]])
  assert.deepEqual(search(2, '15432'), [])
})

test('connection settings keep embedded equals signs and ignore comments', () => {
  assert.deepEqual(parseEnvironment('# example=value\r\nPGUSER=app\r\nPGPASSWORD=x=y\n'), {
    PGUSER: 'app',
    PGPASSWORD: 'x=y',
  })
})
