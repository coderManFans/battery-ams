#!/bin/sh
set -eu
for i in $(seq 1 20); do
  sh mqadmin updateTopic -n rocketmq-namesrv:9876 -c DefaultCluster -t battery-warehouse-events || true
  route=$(sh mqadmin topicRoute -n rocketmq-namesrv:9876 -t battery-warehouse-events 2>&1 || true)
  printf '%s\n' "$route"
  if printf '%s\n' "$route" | grep -q 'broker-a' && ! printf '%s\n' "$route" | grep -qi 'Exception'; then
    exit 0
  fi
  sleep 3
done
exit 1
