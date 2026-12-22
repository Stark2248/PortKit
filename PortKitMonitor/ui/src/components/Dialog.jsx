import React, { useEffect, useRef } from 'react'

export default function Dialog({ busy, close, children, ...props }) {
  const dialog = useRef(null)
  useEffect(() => {
    const element = dialog.current
    element.showModal()
    return () => element.close()
  }, [])
  function cancel(event) {
    event.preventDefault()
    if (!busy) close()
  }
  return (
    <dialog ref={dialog} onCancel={cancel} {...props}>
      {children}
    </dialog>
  )
}
