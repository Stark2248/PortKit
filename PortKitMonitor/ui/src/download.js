// The browser saves large data files straight to disk. The token in the reply works once.
export function downloadExport({ token, file }) {
  const link = document.createElement('a')
  link.href = '/api/exports/' + encodeURIComponent(token)
  link.download = file
  link.click()
}

export function download(kit) {
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([kit.text + '\n'], { type: 'text/plain' }))
  link.download = kit.file
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 5000)
}
