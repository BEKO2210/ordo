#!/bin/bash
# run.sh <folder>: starts the test servers on 127.0.0.1 and writes <folder>/servers.properties, which
# the RealServer tests find through ORDO_TEST_SERVERS=<folder>.
# Stop them with: docker rm -f ordo-test-servers
set -euo pipefail
FOLDER=$(realpath "$1")
mkdir -p "$FOLDER/data"
cd "$(dirname "$0")"
docker build -q --build-arg TEST_UID="$(id -u)" -t ordo-test-servers .
docker rm -f ordo-test-servers > /dev/null 2>&1 || true
PASSWORD=$(head -c 12 /dev/urandom | base64 | tr -dc a-zA-Z0-9)
docker run -d --rm --name ordo-test-servers -e PASSWORD="$PASSWORD" -v "$FOLDER/data:/srv/data" \
  -p 127.0.0.1:10022:22 -p 127.0.0.1:10445:445 -p 127.0.0.1:10080:80 \
  -p 127.0.0.1:10021:21 -p 127.0.0.1:10100-10149:10100-10149 ordo-test-servers
printf 'password=%s\nsftp=10022\nsmb=10445\nwebdav=10080\nftp=10021\n' "$PASSWORD" > "$FOLDER/servers.properties"
