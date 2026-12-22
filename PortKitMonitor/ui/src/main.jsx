import React from 'react'
import { createRoot } from 'react-dom/client'
import App from './App'
import './styles/base.css'
import './styles/dashboard.css'
import './styles/dialogs.css'
import './styles/logs.css'
import './styles/responsive.css'
import './styles/metrics.css'

createRoot(document.getElementById('root')).render(<App />)
