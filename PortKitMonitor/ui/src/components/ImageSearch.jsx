import React, { useState } from 'react'
import { searchImages } from '../api/monitor.js'

export function ImageResults({ results, onSelect, onCustom }) {
  const [copied, setCopied] = useState('')
  const [failed, setFailed] = useState('')
  async function copy(name) {
    setCopied('')
    setFailed('')
    try {
      await navigator.clipboard.writeText(name)
      setCopied(name)
    } catch {
      setFailed(name)
    }
  }
  return (
    <>
      <p role="status">{results.length ? 'Showing ' + results.length + ' Docker Hub results' : 'No matches. Try a shorter name or clear the official filter.'}</p>
      <ul className="image-results">
        {results.map((item) => (
          <li key={item.name}>
            <div className="line">
              <a href={item.url} target="_blank" rel="noopener noreferrer">{item.name} ↗</a>
              <small>{item.stars.toLocaleString()} stars</small>
            </div>
            {item.official && <strong>Docker Official Image</strong>}
            <p>{item.description}</p>
            <div className="line">
              {item.service && <button type="button" className="primary" onClick={() => onSelect(item.service)}>Set up {item.templateImage}</button>}
              <button type="button" className={item.service ? '' : 'primary'} onClick={() => onCustom(item)}>Run custom image</button>
              <button type="button" onClick={() => copy(item.name)}>
                {copied === item.name ? 'Copied' : failed === item.name ? 'Select name manually' : 'Copy name'}
              </button>
            </div>
          </li>
        ))}
      </ul>
    </>
  )
}

export default function ImageSearch({ onSelect, onCustom }) {
  const [query, setQuery] = useState('')
  const [official, setOfficial] = useState(false)
  const [results, setResults] = useState(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  function reset() {
    setResults(null)
    setError('')
  }
  async function submit(event) {
    event.preventDefault()
    if (busy || !query.trim()) return
    reset()
    setBusy(true)
    try {
      setResults(await searchImages(query.trim(), official))
    } catch (e) {
      setError(e.message)
    } finally {
      setBusy(false)
    }
  }
  return (
    <form className="image-search" onSubmit={submit}>
      <fieldset disabled={busy}>
        <label htmlFor="image-name">Docker Hub repository</label>
        <div className="line">
          <input id="image-name" type="search" autoFocus required maxLength={128} placeholder="nginx or grafana/grafana"
            value={query} onChange={(e) => { reset(); setQuery(e.target.value) }} />
          <button type="submit" disabled={!query.trim()} className="primary">{busy ? 'Searching…' : 'Search'}</button>
        </div>
        <label><input type="checkbox" checked={official} onChange={(e) => { reset(); setOfficial(e.target.checked) }} /> Docker Official Images only</label>
      </fieldset>
      <p>Search sends the name to Docker Hub. Review the publisher before running a custom image.</p>
      {error && <p role="alert">{error}</p>}
      {results && <ImageResults results={results} onSelect={onSelect} onCustom={onCustom} />}
    </form>
  )
}
