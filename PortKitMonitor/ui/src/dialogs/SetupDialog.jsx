import React from 'react'
import ImageSearch from '../components/ImageSearch'
import CustomImage, { CustomConnection } from '../components/CustomImage'
import Dialog from '../components/Dialog'
import Icon from '../components/Icon'
import ConnectionKit from '../components/ConnectionKit'
import ProvisionProgress from '../components/ProvisionProgress'
import DesktopClients from '../components/DesktopClients'
import KafkaUi from '../components/KafkaUi'
import RedisInsight from '../components/RedisInsight'
import ServiceConsole, { serviceHints } from '../components/ServiceConsole'
import { useServerSetup } from '../hooks/useServerSetup.js'
import { isDatabase } from '../servers.js'

export default function SetupDialog(props) {
  const [started, setStarted] = React.useState(null)
  const custom = started || (props.row?.service === 'custom' && props.row)
  if (!custom) return <ServiceSetup {...props} onStarted={setStarted} />
  const live = props.rows?.find((r) => r.id === custom.id) || custom
  return (
    <Dialog aria-labelledby="custom-title" close={props.close}>
      <h2 id="custom-title">{started ? 'Custom server started' : 'Connection details'}</h2>
      <CustomConnection server={live} />
      <div className="footer"><button className="primary" onClick={props.close}>Done</button></div>
    </Dialog>
  )
}

function ServiceSetup({ catalog, row, rows, close, onChange, onStarted }) {
  const [searching, setSearching] = React.useState(false)
  const [image, setImage] = React.useState(null)
  const [starting, setStarting] = React.useState(false)
  const {
    accepted, setAccepted,
    service,
    chooseService,
    version,
    setVersion,
    port,
    setPort,
    framework,
    setFramework,
    kit,
    busy,
    progress,
    error,
    created,
    existing,
    live,
    spring,
    create,
  } = useServerSetup({ catalog, row, rows, onChange })
  const versions = catalog.versions?.[service]
  return (
    <Dialog aria-labelledby="setup-title" busy={busy || starting} close={close}>
      <div className="line">
        <h2 id="setup-title">{existing ? 'Connection kit' : image ? 'Run custom image' : 'New server'}</h2>
        <button className="icon" disabled={busy || starting} aria-label="Close" onClick={close}>
          <Icon name="close" />
        </button>
      </div>
      {existing ? (
        <p role="status">
          {created ? 'Started · ' : ''}
          {catalog.services.find((s) => s.id === service)?.name}{version && ' ' + version} · 127.0.0.1:{port}
        </p>
      ) : (
        <div className="setup-switch" hidden={!!image}>
          <button type="button" disabled={busy} aria-pressed={!searching} onClick={() => setSearching(false)}>PortKit services</button>
          <button type="button" disabled={busy} aria-pressed={searching} onClick={() => setSearching(true)}>Search Docker Hub</button>
        </div>
      )}
      {existing && live && isDatabase(service) && (
        <DesktopClients server={live} onChange={onChange} />
      )}
      {existing && live && service === 'kafka' && (
        <KafkaUi key={live.id} server={live} onChange={onChange} />
      )}
      {existing && live && service === 'redis' && (
        <RedisInsight key={live.id} server={live} onChange={onChange} />
      )}
      {existing && live?.consoleName && (
        <ServiceConsole key={live.id} server={live} onChange={onChange} />
      )}
      {searching ? (
        <>
          <div hidden={!!image}>
            <ImageSearch onCustom={setImage} onSelect={(id) => { chooseService(id); setSearching(false) }} />
          </div>
          {image && <CustomImage item={image} busy={starting} setBusy={setStarting} onBack={() => setImage(null)}
            onStarted={onStarted} onChange={onChange} />}
        </>
      ) : (
      <form onSubmit={create}>
        <fieldset disabled={busy}>
          {!existing && (
            <div className="formrow">
              <label>
                Service
                <select value={service} onChange={(e) => chooseService(e.target.value)}>
                  {catalog.services.map((s) => (
                    <option key={s.id} value={s.id}>
                      {s.name}
                    </option>
                  ))}
                </select>
              </label>
              {versions && (
                <label>
                  Version
                  {/* The default keeps the plain service name, which older PortKit versions can read. */}
                  <select value={version} onChange={(e) => setVersion(e.target.value)}>
                    {versions.map((v, i) => <option key={v} value={i ? v : ''}>{v}{i ? '' : ' (default)'}</option>)}
                  </select>
                </label>
              )}
              <label>
                Host port (optional)
                <input
                  type="number"
                  min="1"
                  max="65535"
                  placeholder={kit?.port ? 'Auto · ' + kit.port : 'Auto'}
                  value={port}
                  onChange={(e) => setPort(e.target.value)}
                />
              </label>
            </div>
          )}
          <div className="formrow">
            <label>
              Framework
              <select
                value={spring ? 'spring-boot' : framework}
                onChange={(e) => setFramework(e.target.value)}
              >
                {Object.entries(catalog.frameworks)
                  .filter(([id]) => id !== 'spring-boot-yml')
                  .map(([id, name]) => (
                    <option key={id} value={id}>
                      {name}
                    </option>
                  ))}
              </select>
            </label>
            {spring && (
              <label>
                File format
                <select value={framework} onChange={(e) => setFramework(e.target.value)}>
                  <option value="spring-boot">.properties</option>
                  <option value="spring-boot-yml">YAML (.yml)</option>
                </select>
              </label>
            )}
          </div>
          {!existing && port === '' && (
            <p>Leave blank to use the next available port. PortKit checks again when you start the server.</p>
          )}
          {!existing && serviceHints[service] && <p>{serviceHints[service]}</p>}
          {!existing && service === 'sqlserver' && (
            <label className="erase">
              <input type="checkbox" checked={accepted} onChange={(e) => setAccepted(e.target.checked)} />
              <span>I accept the <a href="https://aka.ms/useterms" target="_blank" rel="noopener noreferrer">SQL Server Developer license terms</a> for development and testing.</span>
            </label>
          )}
          {!existing && service === 'redis' && (
            <p>Redis and RedisInsight run in one container. The first setup downloads both images.
              Open RedisInsight from Connect to browse and edit keys.</p>
          )}
          {!existing && service === 'kafka' && (
            <p>PortKit downloads Kafka and Kafbat UI together and builds one local container.
              Open the read/write UI from Connect once Kafka is ready.</p>
          )}
          {!existing && service === 'oracle' && (
            <p>
              Oracle Database Free uses service name FREEPDB1. The first image download can take
              several minutes.
            </p>
          )}
          {error && <p role="alert">{error}</p>}
          {!existing && (
            <div className="footer create">
              <button type="button" onClick={close}>
                Cancel
              </button>
              <button className="primary" disabled={!kit || (service === 'sqlserver' && !accepted)} type="submit">
                <Icon name="start" />
                {busy ? 'Starting…' : 'Start server'}
              </button>
            </div>
          )}
          {busy && <ProvisionProgress state={progress} />}
          {kit && (
            <>
              <h3>{existing ? 'Configuration' : 'Connection preview'}</h3>
              <ConnectionKit key={kit.text} kit={kit} />
            </>
          )}
          {existing && (
            <div className="footer">
              <button type="button" className="primary" onClick={close}>
                Done
              </button>
            </div>
          )}
        </fieldset>
      </form>
      )}
    </Dialog>
  )
}
