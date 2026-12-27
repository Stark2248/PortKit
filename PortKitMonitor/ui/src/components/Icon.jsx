import React from 'react'
const paths = {
  logs: 'M3 4h18v16H3z M7 9l3 3-3 3 M13 15h4',
  power: 'M12 2v10 M6 5a9 9 0 1 0 12 0',
  trash: 'M3 6h18 M9 6V3h6v3 M5 6l1 15h12l1-15 M10 10v7 M14 10v7',
  logo: 'M2 7l10-5 10 5-10 5z M2 12l10 5 10-5 M2 17l10 5 10-5',
  servers: 'M3 3h18v7H3z M3 14h18v7H3z M7 6.5h1 M7 17.5h1',
  running: 'M2 12h5l3-8 4 16 3-8h5',
  stopped: 'M4 4h16v16H4z M10 9v6 M14 9v6',
  add: 'M12 5v14 M5 12h14',
  close: 'M6 6l12 12M6 18L18 6',
  refresh: 'M20 5v6h-6 M4 19v-6h6 M20 11a8 8 0 0 0-15-3 M4 13a8 8 0 0 0 15 3',
  start: 'M6 4l13 8-13 8z',
  stop: 'M5 5h14v14H5z',
  db: 'M4 6a8 3 0 1 0 16 0A8 3 0 1 0 4 6 M4 6v12a8 3 0 1 0 16 0V6 M4 12a8 3 0 1 0 16 0',
  code: 'M7 7l-5 5 5 5 M17 7l5 5-5 5 M14 4l-4 16',
  download: 'M12 3v12 M7 10l5 5 5-5 M4 16v5h16v-5',
  search: 'M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0 M15 15l6 6',
  edit: 'M4 20h4l10.5-10.5-4-4L4 16v4z M13.5 6.5l4 4',
}
export default function Icon({ name }) {
  return (
    <svg aria-hidden="true" viewBox="0 0 24 24">
      <path d={paths[name]} />
    </svg>
  )
}
