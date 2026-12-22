FROM {{uiImage}} AS ui
FROM {{brokerImage}}
COPY --from=ui /api.jar /opt/kafbat/api.jar
COPY --from=ui /usr/lib/jvm/zulu25-ca /opt/kafbat/java
COPY <<'SCRIPT' /opt/portkit-start.sh
#!/bin/bash
set -u
/etc/kafka/docker/run &
broker=$!
# Keep UI settings out of the broker's KAFKA_* configuration.
KAFKA_CLUSTERS_0_NAME="PortKit-${PORTKIT_BROKER_PORT}" \
KAFKA_CLUSTERS_0_BOOTSTRAPSERVERS=kafka:29092 \
KAFKA_CLUSTERS_0_READONLY=false DYNAMIC_CONFIG_ENABLED=false \
  /opt/kafbat/java/bin/java --add-opens java.rmi/javax.rmi.ssl=ALL-UNNAMED -jar /opt/kafbat/api.jar &
ui=$!
shutdown() {
  trap - TERM INT
  kill -TERM "$ui" "$broker" 2>/dev/null || true
  wait "$ui" "$broker" 2>/dev/null || true
}
trap 'shutdown; exit 0' TERM INT
wait -n "$broker" "$ui"
shutdown
exit 1
SCRIPT
CMD ["/bin/bash", "/opt/portkit-start.sh"]
