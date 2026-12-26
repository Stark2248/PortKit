import React, { useState } from 'react'
import Icon from './Icon'
import ServerRow from './ServerRow'
import { ResourceSummary } from './ResourceStrip'
import ProjectGroup from './ProjectGroup'
import { filters, filterServers, groupServers, partitionByWorkspace, summarizeMetrics } from '../servers.js'

function WorkspaceChip({ label, count, color, active, multi, onClick, onDropServer }) {
  const [dragOver, setDragOver] = useState(false)
  return (
    <button
      className={'workspace-chip' + (active ? ' active' : '') + (multi ? ' multi' : '') + (dragOver ? ' drop-target' : '')}
      aria-pressed={active}
      onClick={onClick}
      onDragOver={onDropServer ? (e) => {
        e.preventDefault()
        e.dataTransfer.dropEffect = 'move'
        if (!dragOver) setDragOver(true)
      } : undefined}
      onDragLeave={onDropServer ? () => setDragOver(false) : undefined}
      onDrop={onDropServer ? (e) => {
        e.preventDefault()
        setDragOver(false)
        const serverId = e.dataTransfer.getData('text/portkit-server') || e.dataTransfer.getData('text/plain')
        if (serverId) onDropServer(serverId)
      } : undefined}
    >
      {multi && (
        <span className="workspace-check" aria-hidden="true">{active ? '✓' : ''}</span>
      )}
      {color && <span className="workspace-dot" style={{ background: color }} aria-hidden="true" />}
      <span>{label}</span>
      <b>{count}</b>
    </button>
  )
}

export default function ServerList({
  rows,
  title,
  busy,
  offline,
  perform,
  onConnect,
  onLogs,
  onDrop,
  onData,
  onAll,
  onKit,
  resources,
  onMetrics,
  workspaces = [],
  onNewWorkspace,
  onEditWorkspace,
  onMoveWorkspace,
}) {
  const [filter, setFilter] = useState(0)
  const [query, setQuery] = useState('')
  const [selectedWorkspaces, setSelectedWorkspaces] = useState([])
  const [view, setView] = useState('blocks')
  const [unassignedDragOver, setUnassignedDragOver] = useState(false)

  const reset = () => {
    setFilter(0)
    setQuery('')
    setSelectedWorkspaces([])
  }

  const allRows = rows || []
  const visible = filterServers(allRows, filters[filter], query, title)
  const { groups: wsGroups, unassigned } = partitionByWorkspace(visible, workspaces)
  const allPartition = partitionByWorkspace(allRows, workspaces)

  const validSelected = selectedWorkspaces.filter(
    (id) => id === 'unassigned' || workspaces.some((ws) => ws.id === id),
  )
  const isAll = validSelected.length === 0
  const isMultiMode = view === 'blocks' && workspaces.length > 0
  const isMultiSelected = view === 'blocks' && validSelected.length > 1

  const toggleWorkspace = (id) => {
    if (view !== 'blocks') {
      setSelectedWorkspaces((prev) => (prev.length === 1 && prev[0] === id ? [] : [id]))
      return
    }
    setSelectedWorkspaces((prev) => {
      const current = prev.filter((item) => item === 'unassigned' || workspaces.some((ws) => ws.id === item))
      return current.includes(id) ? current.filter((item) => item !== id) : [...current, id]
    })
  }

  const switchView = (nextView) => {
    setView(nextView)
    if (nextView === 'list' && validSelected.length > 1) {
      setSelectedWorkspaces([validSelected[0]])
    }
  }

  const showWorkspaceGroups = isAll
    ? wsGroups
    : wsGroups.filter((g) => validSelected.includes(g.workspaceId))

  const showUnassigned = isAll || validSelected.includes('unassigned')
  const showEmptyWorkspace = (group) => !query.trim() && (isAll || validSelected.includes(group.workspaceId))
  const renderedWsGroups = showWorkspaceGroups.filter((g) => g.rows.length > 0 || showEmptyWorkspace(g))
  const hasVisibleItems = renderedWsGroups.length > 0 || (showUnassigned && unassigned.length > 0)

  return (
    <>
      <div className="stats">
        {filters.map(({ label, icon, matches: match }, i) => (
          <button
            key={label}
            className={icon}
            aria-pressed={filter === i}
            onClick={() => {
              setFilter(i)
              setQuery('')
            }}
          >
            <span className="badge">
              <Icon name={icon} />
            </span>
            <span>
              {label}
              <b>{offline || !rows ? '–' : rows.filter(match).length}</b>
            </span>
          </button>
        ))}
      </div>
      <ResourceSummary data={resources} open={() => onMetrics()} />
      <div className="workspace-bar line" role="region" aria-label="Project workspaces">
        <div className="workspace-chips line">
          <WorkspaceChip
            label="All"
            count={allRows.length}
            active={isAll}
            onClick={() => setSelectedWorkspaces([])}
          />
          {workspaces.map((ws) => {
            const count = allPartition.groups.find((g) => g.workspaceId === ws.id)?.rows.length || 0
            return (
              <WorkspaceChip
                key={ws.id}
                label={ws.name}
                count={count}
                color={ws.color}
                multi={isMultiMode}
                active={validSelected.includes(ws.id)}
                onClick={() => toggleWorkspace(ws.id)}
                onDropServer={(serverId) => onMoveWorkspace(serverId, ws.id)}
              />
            )
          })}
          {workspaces.length > 0 && (
            <WorkspaceChip
              label="Unassigned"
              count={allPartition.unassigned.length}
              multi={isMultiMode}
              active={validSelected.includes('unassigned')}
              onClick={() => toggleWorkspace('unassigned')}
              onDropServer={(serverId) => onMoveWorkspace(serverId, null)}
            />
          )}
        </div>
        {onNewWorkspace && (
          <button className="workspace-new" disabled={!!busy || !!offline} onClick={onNewWorkspace}>
            <Icon name="add" />
            New workspace
          </button>
        )}
      </div>
      <section className={view === 'blocks' ? ('blocks-view' + (isMultiSelected ? ' multi-workspace-view' : '')) : 'list-view'}>
        <div className="line toolbar">
          <div className="search">
            <Icon name="search" />
            <input
              aria-label="Search servers"
              type="search"
              placeholder="Search by server, project or port"
              value={query}
              onChange={(e) => setQuery(e.target.value)}
            />
          </div>
          <div className="line toolbar-actions">
            {isMultiSelected && (
              <small className="multi-hint">{validSelected.length} workspaces selected · hover a service to expand</small>
            )}
            <div className="view-toggle" role="group" aria-label="Layout view">
              <button
                type="button"
                aria-pressed={view === 'blocks'}
                onClick={() => switchView('blocks')}
              >
                Blocks
              </button>
              <button
                type="button"
                aria-pressed={view === 'list'}
                onClick={() => switchView('list')}
              >
                List
              </button>
            </div>
            <button className="refresh" disabled={!!busy} onClick={() => perform()}>
              <Icon name="refresh" />
              {busy === 'refresh' ? 'Refreshing…' : 'Refresh'}
            </button>
          </div>
        </div>
        {view === 'list' && (
          <div className="columns grid">
            <span>Server / project</span>
            <span>Port</span>
            <span>Status</span>
            <span>Auto-stop</span>
            <span>Actions</span>
          </div>
        )}
        {!hasVisibleItems && (
          <div className="empty">
            {!rows ? (
              'Waiting for the local backend…'
            ) : !rows.length && !renderedWsGroups.length ? (
              'No servers yet. Choose New server to get started.'
            ) : (
              <>
                No matching servers. <button onClick={reset}>Clear filters</button>
              </>
            )}
          </div>
        )}

        <div className={isMultiSelected ? 'multi-workspace-grid' : 'workspace-groups-stack'}>
        {renderedWsGroups.map((group) => {
          const wsObj = workspaces.find((ws) => ws.id === group.workspaceId)
          return (
            <ProjectGroup
              key={'workspace:' + group.workspaceId}
              group={{ ...group, releasedIds: wsObj.releasedIds || [] }}
              busy={busy}
              offline={offline}
              metrics={summarizeMetrics(group.rows, resources?.current)}
              droppable
              onDropServer={(serverId) => onMoveWorkspace(serverId, group.workspaceId)}
              onAll={onAll}
              onKit={() => onKit(group)}
              onEdit={() => onEditWorkspace(wsObj)}
              emptyText="Drag a server here or use its workspace selector to add it."
            >
              {group.rows.map((row) => server(row, group.workspaceId))}
            </ProjectGroup>
          )
        })}

        {showUnassigned && (unassigned.length > 0 || (workspaces.length > 0 && validSelected.includes('unassigned'))) && (
          <div
            className={workspaces.length > 0 ? ('unassigned-section' + (unassignedDragOver ? ' drop-target' : '')) : ''}
            onDragOver={workspaces.length > 0 ? (e) => {
              e.preventDefault()
              e.dataTransfer.dropEffect = 'move'
              if (!unassignedDragOver) setUnassignedDragOver(true)
            } : undefined}
            onDragLeave={workspaces.length > 0 ? (e) => {
              if (!e.currentTarget.contains(e.relatedTarget)) setUnassignedDragOver(false)
            } : undefined}
            onDrop={workspaces.length > 0 ? (e) => {
              e.preventDefault()
              setUnassignedDragOver(false)
              const serverId = e.dataTransfer.getData('text/portkit-server') || e.dataTransfer.getData('text/plain')
              if (serverId) onMoveWorkspace(serverId, null)
            } : undefined}
          >
            {workspaces.length > 0 && (
              <div className="line unassigned-head">
                <strong>Unassigned</strong>
                <small>{unassigned.length} {unassigned.length === 1 ? 'server' : 'servers'}</small>
              </div>
            )}
            {unassigned.length === 0 && workspaces.length > 0 && (
              <div className="workspace-empty">All visible servers are assigned to workspaces.</div>
            )}
            <div className="unassigned-items">
              {groupServers(unassigned).map((group) => group.rows.length < 2 ? group.rows.map((row) => server(row, '')) : (
                <ProjectGroup key={'project:' + group.dir} group={group} busy={busy} offline={offline}
                  onAll={onAll} onKit={() => onKit(group)}>
                  {group.rows.map((row) => server(row, ''))}
                </ProjectGroup>
              ))}
            </div>
          </div>
        )}
        </div>
      </section>
    </>
  )

  function server(row, workspaceId) {
    return (
      <ServerRow
        metrics={resources?.current?.[row.id]}
        alerts={resources?.active?.filter((event) => event.id === row.id)}
        onMetrics={() => onMetrics(row)}
        key={row.id}
        server={row}
        name={title(row)}
        busy={busy}
        offline={offline}
        perform={(r, action, body) => workspaceId && action === 'start'
          ? onAll([r], action, workspaceId) : perform(r, action, body)}
        onConnect={() => onConnect(row)}
        onLogs={() => onLogs(row)}
        onDrop={() => onDrop(row)}
        onData={() => onData(row)}
        workspaces={workspaces}
        workspaceId={workspaceId}
        onMoveWorkspace={onMoveWorkspace}
      />
    )
  }
}
