import { useState, useEffect, useCallback } from 'react'
import {
  listWorkspaces,
  createWorkspace,
  updateWorkspace,
  deleteWorkspace,
  assignWorkspace,
} from '../api/monitor.js'

export function useWorkspaces() {
  const [workspaces, setWorkspaces] = useState([])
  const [error, setError] = useState('')
  const [saving, setSaving] = useState(false)

  const reload = useCallback(async () => {
    try {
      const data = await listWorkspaces()
      setWorkspaces(Array.isArray(data) ? data : [])
      setError('')
    } catch {
      // Monitor offline state is surfaced by useServers.
    }
  }, [])

  useEffect(() => {
    reload()
  }, [reload])

  async function create(payload) {
    setSaving(true)
    setError('')
    try {
      const created = await createWorkspace(payload)
      setWorkspaces((prev) => [...prev, created])
      return created
    } finally {
      setSaving(false)
    }
  }

  async function update(id, payload) {
    setSaving(true)
    setError('')
    try {
      const updated = await updateWorkspace(id, payload)
      setWorkspaces((prev) => prev.map((ws) => (ws.id === id ? updated : ws)))
      return updated
    } finally {
      setSaving(false)
    }
  }

  async function remove(id) {
    setSaving(true)
    setError('')
    try {
      await deleteWorkspace(id)
      setWorkspaces((prev) => prev.filter((ws) => ws.id !== id))
    } finally {
      setSaving(false)
    }
  }

  async function assign(serverId, workspaceId) {
    setError('')
    try {
      const updated = await assignWorkspace(serverId, workspaceId)
      setWorkspaces(Array.isArray(updated) ? updated : [])
      return true
    } catch (e) {
      setError(e.message)
      return false
    }
  }

  return { workspaces, error, saving, reload, create, update, remove, assign }
}
