#!/bin/sh
# Measures a SentinelFlow image with Redis, each on its own CPUs of this machine: 4 for SentinelFlow, 2 for Redis,
# 4 for the load. Needs only Docker and at least 10 CPUs. Example: tools/benchmark/run.sh sentinelflow:local
set -eu
image=${1:?Usage: tools/benchmark/run.sh <image> [connections] [seconds]}
connections=${2:-64}
seconds=${3:-20}
name=sentinelflow-benchmark
here=$(cd "$(dirname "$0")" && { pwd -W 2>/dev/null || pwd; }) # -W: Git Bash on Windows
export MSYS_NO_PATHCONV=1

cleanup() {
  docker rm -fv $name $name-redis >/dev/null 2>&1 || true
  docker network rm $name >/dev/null 2>&1 || true
}
trap cleanup EXIT
cleanup
docker network create $name >/dev/null
docker run -d --name $name-redis --network $name --cpuset-cpus 4,5 redis:8-alpine >/dev/null
docker run -d --name $name --network $name --cpuset-cpus 0-3 --memory 1g \
  -e SPRING_DATA_REDIS_HOST=$name-redis -e RATELIMITER_SECURITY_IP_WHITELIST= \
  -e API_KEYS=benchmark -e ADMIN_PASSWORD="$(head -c 16 /dev/urandom | od -An -tx1 | tr -d ' \n')" \
  -e RATELIMITER_CAPACITY=1000000 -e RATELIMITER_REFILLRATE=1000000 \
  -e SPRING_APPLICATION_JSON='{"ratelimiter.keys[bench:1].capacity":10,"ratelimiter.keys[bench:1].refillRate":1}' \
  ${DOCKER_OPTIONS:-} "$image" >/dev/null

load() { # keys seconds
  docker run --rm --network $name --cpuset-cpus 6-9 -v "$here/check.lua:/check.lua:ro" -e KEYS="$1" alpine:3.23 \
    sh -c "apk add -q --no-progress wrk && wrk -t4 -c$connections -d$2s -s /check.lua http://$name:8080/api/ratelimit/check" | grep '^|'
}
until docker run --rm --network $name alpine:3.23 wget -qO /dev/null http://$name:8080/actuator/health/readiness 2>/dev/null; do sleep 1; done
load 1000 30 >/dev/null # the JVM needs a while to reach its speed

echo "$image, $connections connections"
echo
echo "| Keys | Allowed | Requests/s | p50 | p95 | p99 | Errors |"
echo "| --- | --- | --- | --- | --- | --- | --- |"
for keys in 1 1000 100000; do
  load $keys "$seconds"
done
${BEFORE_CLEANUP:-true}
echo
docker stats --no-stream --format 'Memory afterwards: {{.Name}} {{.MemUsage}}' $name $name-redis
