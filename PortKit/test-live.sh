#!/bin/bash
# Checks data commands against a real Docker engine. It needs a running monitor and creates and removes its own test project.
# Usage: PortKit/test-live.sh SERVICE   where SERVICE is postgres@17, mysql@8.0, mongodb@7.0 or a default version
set -euo pipefail
spec="$1"; service="${spec%@*}"
cli="$(cd "$(dirname "$0")" && pwd)/portkit"
project="$(mktemp -d)"
pk() { "$cli" "$@" --project "$project"; }
container() { docker ps -q --filter "label=com.docker.compose.project.working_dir=$(cd "$project" && pwd -P)" --filter "label=com.docker.compose.service=$service"; }
port() { docker port "$(container)" | head -1 | sed 's/.*://'; }
cleanup() {
  code=$?
  [ "$code" = 0 ] || pk logs || true
  name="portkit-$(cd "$project" && pwd -P | tr -d '\n' | sha256sum | cut -c1-12)"
  pk down || true
  docker volume ls -q | grep -E "^(${name}_|portkit-snap-${name#portkit-}-)" | xargs -r docker volume rm || true
  rm -rf "$project"
  exit "$code"
}
trap cleanup EXIT

case "$service" in
  postgres)
    printf 'create table item(id int);\ninsert into item values (1);\n' > "$project/seed"
    printf 'select 1;\nbroken;\n' > "$project/bad"
    echo 'insert into item values (2);' > "$project/more"
    count() { docker exec "$(container)" psql -U app -d app -tAc 'select count(*) from item' 2>/dev/null || echo none; } ;;
  mysql)
    printf 'create table item(id int);\ninsert into item values (1);\n' > "$project/seed"
    printf 'select 1;\nbroken;\n' > "$project/bad"
    echo 'insert into item values (2);' > "$project/more"
    count() { docker exec -e MYSQL_PWD=LocalDev42 "$(container)" mysql -uapp -N -e 'select count(*) from item' app 2>/dev/null || echo none; } ;;
  mongodb)
    echo 'db.item.insertOne({id:1})' > "$project/seed"
    printf 'print(1)\nthrow new Error("broken")\n' > "$project/bad"
    echo 'db.item.insertOne({id:2})' > "$project/more"
    count() { docker exec "$(container)" mongosh --quiet -u app -p LocalDev42 --authenticationDatabase admin app --eval 'const n=db.item.countDocuments(); print(n || "none")'; } ;;
esac
expect() { actual="$(count | tail -1)"; [ "$actual" = "$1" ] || { echo "FAILED: $2. Expected $1, found $actual"; exit 1; }; echo "ok: $2"; }

pk up "$spec" > /dev/null
expect none "starts empty"
pk seed "$service" "$project/seed"
expect 1 "seed loads"
if pk seed "$service" "$project/bad"; then echo "FAILED: a broken seed file was accepted"; exit 1; fi
pk snapshot "$service" first
pk seed "$service" "$project/more"
expect 2 "server works after a snapshot"
echo wrong | pk restore "$service" first
expect 2 "a wrong port changes nothing"
port | pk restore "$service" first
expect 1 "restore brings the snapshot back"
automatic="$(pk snapshots "$service" | grep -o '^auto-[0-9-]*' | tail -1)"
port | pk restore "$service" "$automatic"
expect 2 "the automatic snapshot undoes a restore"
port | pk reset "$service"
expect none "reset empties the server"
pk seed "$service" "$project/seed"
expect 1 "the application user works after a reset"
pk export-data "$service" "$project/data.tar.gz"
if pk export-data "$service" "$project/data.tar.gz"; then echo "FAILED: an export was overwritten"; exit 1; fi
pk seed "$service" "$project/more"
expect 2 "server works after an export"
head -c 5000 "$project/data.tar.gz" > "$project/damaged.tar.gz"
if port | pk import-data "$service" "$project/damaged.tar.gz"; then echo "FAILED: a damaged file was accepted"; exit 1; fi
expect 2 "a damaged file changes nothing"
port | pk import-data "$service" "$project/data.tar.gz"
expect 1 "import brings the exported data back"
pk seed "$service" "$project/more"
expect 2 "the application user works after an import"
for i in 1 2 3; do port | pk reset "$service" > /dev/null; done
[ "$(pk snapshots "$service" | grep -c '^auto-')" = 3 ] && pk snapshots "$service" | grep -q '^first ' || { echo "FAILED: snapshot clean-up"; exit 1; }
echo "ok: keeps three automatic snapshots and every named one"
pk down
"$cli" run --project "$project" -- sh -c 'env | grep -E "^(DATABASE_URL|MYSQL_PORT|MONGODB_URI)=" > /dev/null'
expect none "run starts the services and passes the settings"
if "$cli" run --project "$project" -- sh -c 'exit 7'; then exit 1; else [ $? = 7 ]; fi
echo "Live data tests passed for $spec."
