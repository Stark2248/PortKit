export async function request(path, body) {
  const file = body instanceof Blob
  const options =
    body === undefined
      ? {}
      : {
          method: 'POST',
          headers: { 'Content-Type': file ? 'application/octet-stream' : 'application/json', 'X-PortKit': 'monitor' },
          body: file ? body : JSON.stringify(body),
        }
  const response = await fetch('/api/' + path, options)
  const data = await response.json()
  if (!response.ok) throw new Error(data.error || 'Refresh and try again.')
  return data
}
