import React, { useState } from 'react'
import Header from './components/Header'
import Icon from './components/Icon'
import ClosedMonitor from './components/ClosedMonitor'
import ServerList from './components/ServerList'
import DropDialog from './dialogs/DropDialog'
import SetupDialog from './dialogs/SetupDialog'
import LogsDialog from './dialogs/LogsDialog'
import ExitDialog from './dialogs/ExitDialog'
import UpdateDialog from './dialogs/UpdateDialog'
import { useServers } from './hooks/useServers.js'
import { useResources } from './hooks/useResources.js'
import { useWorkspaces } from './hooks/useWorkspaces.js'
import MetricsDialog from './dialogs/MetricsDialog'
import DataDialog from './dialogs/DataDialog'
import SavedDataDialog from './dialogs/SavedDataDialog'
import ProjectKitDialog from './dialogs/ProjectKitDialog'
import WorkspaceDialog from './dialogs/WorkspaceDialog'

function Dashboard({ onExit }) {
  const { catalog, version, rows, busy, error, offline, notice, dismiss, perform, performAll, refresh } = useServers()
  const ws = useWorkspaces()
  const [inventoryVersion, setInventoryVersion] = useState(0)
  const [modal, setModal] = useState(null)
  const resources = useResources(inventoryVersion)
  const close = () => setModal(null)
  const title = (row) =>
    row.image || catalog.services.find((service) => service.id === row.service)?.name || row.service
  function reloadInventory() {
    setInventoryVersion((version) => version + 1)
    refresh()
    ws.reload()
  }

  const launcher = catalog?.launcher || "java -jar target/monitor-1.0.jar"
  return (
    <>
      <Header platform={catalog?.platform} version={version} busy={busy} onExit={() => setModal({ type: 'exit' })}
        onUpdates={() => setModal({ type: 'updates' })} />
      <main>
        <div className="line heading">
          <h1>Local servers</h1>
          <div className="line">
            <button disabled={!catalog || !!busy || !!offline} onClick={() => setModal({ type: 'saved' })}>
              <Icon name="db" />
              Saved data
            </button>
            <button
              className="primary"
              disabled={!catalog || !!busy}
              onClick={() => setModal({ type: 'setup' })}
            >
              <Icon name="add" />
              New server
            </button>
          </div>
        </div>
        {(offline || error || ws.error) && <p role="alert">{offline || error || ws.error}</p>}
        {notice && (
          <div className="line notice" role="status">
            {notice}
            <button className="icon" aria-label="Dismiss" onClick={dismiss}>
              <Icon name="close" />
            </button>
          </div>
        )}
        <ServerList
          resources={resources.data}
          onMetrics={(row) => setModal({ type: 'metrics', row })}
          rows={rows}
          title={title}
          busy={busy || ws.saving}
          offline={offline}
          perform={perform}
          key={inventoryVersion}
          onConnect={(row) => setModal({ type: 'setup', row })}
          onLogs={(row) => setModal({ type: 'logs', row })}
          onDrop={(row) => setModal({ type: 'drop', row })}
          onData={(row) => setModal({ type: 'data', row })}
          onAll={(rows, action, id) => performAll(rows, action, id, ws.reload)}
          onKit={(group) => setModal({ type: 'kit', group })}
          workspaces={ws.workspaces}
          onNewWorkspace={() => setModal({ type: 'workspace' })}
          onEditWorkspace={(workspace) => setModal({ type: 'workspace', workspace })}
          onMoveWorkspace={ws.assign}
        />
        <p className="note">
          Auto-stop waits for the chosen time without incoming traffic or open connections. PortKit
          remembers the choice and starts a new interval whenever it restarts.
        </p>
      </main>
      {modal?.type === 'metrics' && (
        <MetricsDialog id={modal.row?.id || 'all'}
          title={modal.row ? title(modal.row) + ' · ' + modal.row.port : 'All servers'}
          resources={resources} close={close} />
      )}
      {modal?.type === 'data' && (
        <DataDialog row={rows?.find((r) => r.id === modal.row.id) || modal.row} name={title(modal.row) + ' · ' + modal.row.port} close={close} onChange={refresh} />
      )}
      {modal?.type === 'saved' && <SavedDataDialog close={close} onChange={refresh} />}
      {modal?.type === 'kit' && <ProjectKitDialog group={modal.group} frameworks={catalog.frameworks} close={close} />}
      {modal?.type === 'workspace' && (
        <WorkspaceDialog
          workspace={modal.workspace}
          busy={ws.saving}
          onSave={(payload) => modal.workspace ? ws.update(modal.workspace.id, payload) : ws.create(payload)}
          onDelete={ws.remove}
          close={close}
        />
      )}
      {modal?.type === 'updates' && <UpdateDialog close={close} />}
      {modal?.type === 'logs' && (
        <LogsDialog server={modal.row} name={title(modal.row)} close={close} />
      )}
      {modal?.type === 'exit' && <ExitDialog launcher={launcher} close={close} onExit={() => onExit(launcher)} />}
      {modal?.type === 'drop' && (
        <DropDialog
          workspaces={ws.workspaces.filter(w => w.serverIds.includes(modal.row.id))}
          row={modal.row}
          name={title(modal.row)}
          close={close}
          onDrop={(body) => perform(modal.row, 'drop', body)}
        />
      )}
      {modal?.type === 'setup' && (
        <SetupDialog
          catalog={catalog}
          row={modal.row}
          rows={rows}
          close={close}
          onChange={reloadInventory}
        />
      )}
    </>
  )
}

export default function App() {
  const [launcher, setLauncher] = useState(null)
  return launcher ? <ClosedMonitor launcher={launcher} /> : <Dashboard onExit={setLauncher} />
}
