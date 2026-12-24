import test from 'node:test'
import assert from 'node:assert/strict'
import { buildSync } from 'esbuild'
import { createRequire } from 'node:module'
import React from 'react'
import { renderToStaticMarkup } from 'react-dom/server'

function component(path, name = 'default') {
  const { outputFiles } = buildSync({
    entryPoints: [path],
    bundle: true, write: false, platform: 'node', external: ['react'],
  })
  const mod = { exports: {} }
  new Function('module', 'require', outputFiles[0].text)(mod, createRequire(import.meta.url))
  return mod.exports[name]
}

test('image results escape descriptions and only offer matching setups', () => {
  const Results = component('src/components/ImageSearch.jsx', 'ImageResults')
  const results = [
    { name: 'redis', stars: 14, official: true, service: 'redis', templateImage: 'redis:7-alpine' },
    { name: 'other/redis', stars: 2, description: '<img src=x>' },
  ]
  const html = renderToStaticMarkup(React.createElement(Results, { results }))
  assert.equal(html.match(/Set up /g).length, 1)
  assert.equal(html.match(/Run custom image/g).length, 2)
  assert.match(html, /Docker Official Image/)
  assert.match(html, /&lt;img src=x&gt;/)
})

test('resource overview includes memory budget, alert and zero CPU', () => {
  const Summary = component('src/components/ResourceStrip.jsx', 'ResourceSummary')
  const data = {
    current: { all: { cpu: 0, memory: 1536, disk: null } },
    settings: { all: { limits: { memory: { critical: 2048 } } } },
    active: [{ id: 'all', label: 'All servers', metric: 'memory', level: 'warning', value: 1536, threshold: 1400 }],
  }
  const html = renderToStaticMarkup(React.createElement(Summary, { data }))
  assert.match(html, /1.5 GiB \/ 2 GiB/)
  assert.match(html, /0%/)
  assert.match(html, /All servers · Memory warning/)
  assert.match(html, /<progress/)
})

test('global budget and individual thresholds have separate controls', () => {
  const Settings = component('src/components/AlertSettings.jsx')
  const render = id => renderToStaticMarkup(React.createElement(Settings, { id, resources: {} }))
  assert.match(render('all'), /Memory budget/)
  assert.doesNotMatch(render('all'), /CPU critical/)
  for (const label of ['CPU', 'Memory', 'Disk']) assert.ok(render('abc').includes(label + ' critical'))
})

test('live graph keeps gaps and labels the peak and threshold', () => {
  const Chart = component('src/components/ResourceChart.jsx')
  const points = [5, null, 10, 15].map((cpu, i) => ({ cpu, time: 10000 * i }))
  const html = renderToStaticMarkup(React.createElement(Chart, { points, minutes: 5, limits: { warning: 12 }, metric: 'cpu' }))
  assert.match(html, /Peak 15%/)
  assert.match(html, /warning · 12%/)
  assert.match(html, /d="M540 [0-9]+M580 [0-9]+L600 /)
})

test('custom nginx setup defaults to TCP 80 and an automatic host port', () => {
  const Custom = component('src/components/CustomImage.jsx')
  const item = { name: 'nginx', official: true, url: 'https://hub.docker.com/_/nginx' }
  const html = renderToStaticMarkup(React.createElement(Custom, { item }))
  assert.match(html, /nginx:latest/)
  assert.match(html, /127.0.0.1:Auto → 80\/tcp/)
  assert.match(html, /Start server/)
})

test('custom Connect and Drop show actual binding and storage limits', () => {
  const row = { service: 'custom', image: 'nginx:alpine', state: 'running', port: '8282', containerPort: 80 }
  const Setup = component('src/dialogs/SetupDialog.jsx')
  const Drop = component('src/dialogs/DropDialog.jsx')
  const html = renderToStaticMarkup(React.createElement(Setup, { row, rows: [row] }))
  assert.match(html, /href="http:\/\/127.0.0.1:8282\/"/)
  assert.match(html, /CONTAINER_PORT=80/)
  const drop = renderToStaticMarkup(React.createElement(Drop, { row }))
  assert.match(drop, /Files in this container will be lost/)
  assert.doesNotMatch(drop, /Data will be kept|type="checkbox"/)
})

test('header displays the running release beside PortKit only when available', () => {
  const Header = component('src/components/Header.jsx')
  const render = (version) => renderToStaticMarkup(React.createElement(Header, { version }))
  assert.match(render('1.2.8'), /PortKit<small class="version">v1\.2\.8<\/small>/)
  assert.doesNotMatch(render(''), /class="version"/)
})

test('Connect offers the LocalStack resource list only when healthy', () => {
  const Console = component('src/components/ServiceConsole.jsx')
  const render = (health) => renderToStaticMarkup(React.createElement(Console, {
    server: { id: 'local', service: 'localstack', state: 'running', health, consoleUrl: 'http://127.0.0.1:4566/_localstack/health' },
  }))
  assert.match(render('healthy'), /List resources/)
  assert.doesNotMatch(render('starting'), /List resources|href=/)
})

test('new server opens with an optional blank port and automatic allocation', () => {
  const SetupDialog = component('src/dialogs/SetupDialog.jsx')
  const catalog = { services: [{ id: 'postgres', name: 'PostgreSQL', port: 5432 }], frameworks: {} }
  const html = renderToStaticMarkup(React.createElement(SetupDialog, { catalog, rows: [] }))
  assert.match(html, /Search Docker Hub/)
  const field = html.match(/<input type="number"[^>]*>/)[0]
  assert.match(field, /placeholder="Auto"/)
  assert.match(field, /value=""/)
  assert.doesNotMatch(field, /required/)
})

test('saved data offers recreation only when the project folder is known', () => {
  const List = component('src/dialogs/SavedDataDialog.jsx', 'SavedDataList')
  const base = { name: 'v1', kind: 'saved', service: 'postgres', label: 'postgres', size: 1536, created: '2026-01-01T00:00:00Z' }
  const render = (item) => renderToStaticMarkup(React.createElement(List, { items: [item] }))
  assert.match(render({ ...base, dir: '/demo', recreate: true }), /\/demo.*1.5 GiB.*Recreate server.*Delete/)
  const unknown = render({ ...base, dir: '', recreate: false })
  assert.match(unknown, /Project folder unknown/)
  assert.doesNotMatch(unknown, /Recreate server|Delete permanently/)
})

test('secret variables are masked in the custom image summary', () => {
  const Summary = component('src/components/CustomImage.jsx', 'VariableSummary')
  const html = renderToStaticMarkup(React.createElement(Summary, { text: 'DB_PASSWORD=hunter2\nREGION=eu' }))
  assert.match(html, /REGION=eu/)
  assert.doesNotMatch(html, /hunter2/)
})

test('version choice appears only for services that offer one', () => {
  const Setup = component('src/dialogs/SetupDialog.jsx')
  const render = (versions) => renderToStaticMarkup(React.createElement(Setup, {
    catalog: { services: [{ id: 'postgres', name: 'PostgreSQL' }], frameworks: {}, versions }, rows: [] }))
  assert.match(render({ postgres: ['16', '17'] }), /<option value=""[^>]*>16 \(default\)<\/option><option value="17">17/)
  assert.doesNotMatch(render({}), /Version/)
})
