#!/usr/bin/env bash
set -euo pipefail

BOOTSTRAP="kafka-1:9092,kafka-2:9092,kafka-3:9092"
TOPICS=(
  user.events content.events quiz.events payment.events ai.quiz.requested ai.quiz.results file.events
  notifications.requested notifications.delivery notifications.events notifications.retry notifications.dlt
  ai-platform.retry ai-platform.dlt quiz.retry quiz.dlt content.retry content.dlt
  event-receiver.retry event-receiver.dlt
)

for topic in "${TOPICS[@]}"; do
  retention=604800000
  [[ "$topic" == *.dlt ]] && retention=2592000000
  /opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --create --if-not-exists \
    --topic "$topic" --partitions 3 --replication-factor 3 \
    --config min.insync.replicas=2 --config "retention.ms=$retention"
done

/opt/kafka/bin/kafka-topics.sh --bootstrap-server "$BOOTSTRAP" --list
