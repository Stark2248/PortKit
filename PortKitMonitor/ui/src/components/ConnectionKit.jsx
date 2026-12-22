import React, { useState } from 'react'
import { download } from '../download.js'
import Icon from './Icon'
export default function ConnectionKit({ kit }) {
  const [copy, setCopy] = useState('Copy')
  async function copyText() {
    try {
      await navigator.clipboard.writeText(kit.text)
      setCopy('Copied')
    } catch {
      setCopy('Select manually')
    }
    setTimeout(() => setCopy('Copy'), 1800)
  }

  const split = kit.file.startsWith('application-') ? kit.text.indexOf('\n\n') : -1
  return (
    <>
      <div className="snippet">
        <div className="line">
          <code>{kit.file}</code>
          <button type="button" onClick={copyText}>
            {copy}
          </button>
        </div>
        <pre>{split < 0 ? kit.text : kit.text.slice(split + 2)}</pre>
      </div>
      {split >= 0 && (
        <details>
          <summary>Spring profile and Maven dependencies</summary>
          <pre>{kit.text.slice(0, split)}</pre>
        </details>
      )}
      <div className="line export">
        <small>Local credentials · keep private</small>
        <button type="button" onClick={() => download(kit)}>
          <Icon name="download" />
          Download
        </button>
      </div>
    </>
  )
}
