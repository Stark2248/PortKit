import React from 'react'

const size = (bytes) => (bytes / 1048576).toLocaleString(undefined, { maximumFractionDigits: 1 }) + ' MiB'

export default function ProvisionProgress({ state }) {
  if (state?.stage !== 'pull') {
    const label = state?.stage === 'building-redis'
      ? 'Building one local image for Redis and RedisInsight…'
      : state?.stage === 'building'
      ? 'Building one local image for Kafka and Kafbat UI…'
      : state?.stage === 'starting'
      ? 'Starting server and checking health…'
      : 'Checking Docker, port and local images…'
    return (
      <div className="provision-progress" role="status">
        {label}
        <progress aria-label={label} />
      </div>
    )
  }

  const { image, registry, retryReason, layers, downloaded, extracted, bytes, total } = state
  const count = (n) => n + ' of ' + layers + ' layers'
  return (
    <div className="provision-progress">
      <div role="status">
        {retryReason && <p>Docker Hub · {retryReason}. Retrying automatically.</p>}
        <strong>{image}</strong> · {registry}
      </div>
      {layers ? (
        <>
          <div className="line">
            <span>Download</span>
            <span>{total ? size(bytes) + ' / ' + size(total) + ' · ' + Math.floor(bytes * 100 / total) + '%' : count(downloaded)}</span>
          </div>
          <progress aria-label="Image download" value={total ? bytes : downloaded} max={total || layers} />
          <div className="line">
            <span>Extraction</span>
            <span>{count(extracted)}</span>
          </div>
          <progress aria-label="Image extraction" value={extracted} max={layers} />
        </>
      ) : (
        <>
          <span>Fetching image…</span>
          <progress aria-label="Fetching image" />
        </>
      )}
    </div>
  )
}
