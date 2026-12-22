FROM {{brokerImage}} AS redis
FROM {{uiImage}}
USER root
COPY --from=redis /usr/local/bin/redis-server /usr/local/bin/redis-cli /usr/local/bin/
COPY --from=redis /bin/setpriv /usr/local/bin/setpriv
COPY --from=redis /usr/lib/libcap-ng.so.0* /usr/lib/
RUN mkdir -p /var/lib/redis && chown 999:1000 /var/lib/redis && chmod 700 /var/lib/redis
COPY <<'SCRIPT' /opt/portkit-start.sh
#!/bin/sh
set -u
umask 077
# Redis keeps its original volume and UID. RedisInsight owns /data.
/usr/local/bin/setpriv --reuid 999 --regid 1000 --clear-groups redis-server --dir /var/lib/redis &
server=$!
/usr/local/bin/setpriv --reuid node --regid node --clear-groups ./docker-entry.sh node redisinsight/api/dist/src/main &
insight=$!
shutdown() {
  trap - TERM INT
  kill -TERM "$insight" "$server" 2>/dev/null || true
  wait "$insight" "$server" 2>/dev/null || true
}
trap 'shutdown; exit 0' TERM INT
wait -n
shutdown
exit 1
SCRIPT
ENTRYPOINT ["/bin/sh", "/opt/portkit-start.sh"]
