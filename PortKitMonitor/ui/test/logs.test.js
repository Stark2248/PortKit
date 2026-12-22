import test from 'node:test'
import assert from 'node:assert/strict'
import { appendLogs, filterLogs } from '../src/logs.js'
import { streamLogs } from '../src/api/logs.js'

test('log filtering keeps repeated entries and frozen snapshots intact', () => {
  const time = '2026-12-20T10:01:02.003000000Z '
  const snapshot = appendLogs([], [time+'WARN retry', time+'ERROR refused', time+'ERROR refused', time+'ready'], 0)
  const live = appendLogs(snapshot, Array(2002).fill(time+'new'), 4)
  assert.equal(snapshot.length, 4)
  assert.equal(live.length, 2000)
  assert.equal(live[0].key, 6)
  assert.equal(filterLogs(snapshot, 'REFUSED', 'error').length, 2)
  assert.equal(filterLogs(snapshot, '', 'warning')[0].message, 'WARN retry')
  assert.equal(filterLogs(snapshot, 'ready', 'all').length, 1)
  assert.equal(filterLogs(snapshot, 'retry', 'other').length, 0)
})

test('stream decodes split UTF-8 and JSON chunks and uses a scoped POST', async (t) => {
  const signal = new AbortController().signal
  const batches = [{ state: 'live', lines: ['héllo'] }, { state: 'ended', lines: [] }]
  const bytes = new TextEncoder().encode(batches.map((batch) => JSON.stringify(batch)+'\n').join(''))
  t.mock.method(globalThis, 'fetch', async (path, options) => {
    assert.equal(path, '/api/servers/a%2Fb/logs')
    assert.equal(options.signal, signal)
    assert.equal(options.method, 'POST')
    assert.equal(options.headers['X-PortKit'], 'monitor')
    return new Response(new ReadableStream({start(controller) {
      for (const byte of bytes) controller.enqueue(new Uint8Array([byte]))
      controller.close()
    }}))
  })
  const received = []
  await streamLogs('a/b', signal, (batch) => received.push(batch))
  assert.deepEqual(received, batches)
})

test('stream reports errors before and after the response starts', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => Response.json({error:'Server removed'}, {status:400}))
  await assert.rejects(streamLogs('id', undefined, () => {}), /Server removed/)
  fetch.mock.mockImplementation(async () => new Response('{"error":"Docker stopped"}\n'))
  await assert.rejects(streamLogs('id', undefined, () => {}), /Docker stopped/)
  fetch.mock.mockImplementation(async () => new Response('{"state":"live","lines":[]}\n'))
  await assert.rejects(streamLogs('id', undefined, () => {}), /disconnected/)
})
