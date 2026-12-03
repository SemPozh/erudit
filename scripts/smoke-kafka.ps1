param([switch]$Failover,[string]$Project='')
$ErrorActionPreference = 'Stop'
$compose = @('docker','compose')
if($Project){$compose += @('-p',$Project,'-f',(Join-Path $PSScriptRoot '../docker-compose.yml'),'-f',(Join-Path $PSScriptRoot '../docker-compose.demo.yml'),'--profile','demo')}

& $compose[0] $compose[1..($compose.Count-1)] up -d kafka-1 kafka-2 kafka-3 kafka-init
if ($LASTEXITCODE -ne 0) { throw 'Kafka cluster did not start' }

$topics = & $compose[0] $compose[1..($compose.Count-1)] exec -T kafka-1 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-1:9092 --describe
if ($LASTEXITCODE -ne 0) { throw 'Cannot describe Kafka topics' }
$required = @('user.events','content.events','notifications.delivery','notifications.dlt','file.events')
foreach ($topic in $required) {
    $lines = $topics | Select-String "Topic: $([regex]::Escape($topic))"
    if (-not $lines -or ($lines -join "`n") -notmatch 'ReplicationFactor: 3') { throw "$topic does not have RF=3" }
}

$probe = "probe-$([guid]::NewGuid())"
$probe | & $compose[0] $compose[1..($compose.Count-1)] exec -T kafka-1 /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka-1:9092 --topic user.events --producer-property acks=all
if ($LASTEXITCODE -ne 0) { throw 'acks=all produce failed' }

if ($Failover) {
    & $compose[0] $compose[1..($compose.Count-1)] stop kafka-3
    try {
        "failover-$probe" | & $compose[0] $compose[1..($compose.Count-1)] exec -T kafka-1 /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server kafka-1:9092 --topic user.events --producer-property acks=all
        if ($LASTEXITCODE -ne 0) { throw 'Produce failed with one broker down' }
    } finally { & $compose[0] $compose[1..($compose.Count-1)] start kafka-3 }
}

Write-Host 'Kafka smoke PASS: topics, RF=3, acks=all' -ForegroundColor Green
