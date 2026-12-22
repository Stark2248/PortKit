export function download(kit) {
  const link = document.createElement('a')
  link.href = URL.createObjectURL(new Blob([kit.text + '\n'], { type: 'text/plain' }))
  link.download = kit.file
  link.click()
  setTimeout(() => URL.revokeObjectURL(link.href), 5000)
}
