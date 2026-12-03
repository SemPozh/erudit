param([string]$Project='erudit-demo-lab4',[string]$BaseUrl='http://localhost:18089',[switch]$SkipReset)
$ErrorActionPreference='Stop'
if($Project -notmatch '^erudit-demo(?:-[a-z0-9]+)?$'){throw 'Use a disposable erudit-demo project name'}
$root=(Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$compose=@('compose','--project-directory',$root,'-p',$Project,'-f',"$root/docker-compose.yml",'-f',"$root/docker-compose.demo.yml",'--profile','demo')
function Step([string]$name,[scriptblock]$body){Write-Host "[LAB4] $name";& $body;if($LASTEXITCODE -ne 0){throw "$name failed"}}
try {
 if(-not $SkipReset){Step 'fresh Compose environment' {& "$PSScriptRoot/reset-demo.ps1" -Project $Project -Port ([uri]$BaseUrl).Port}}
 Step 'platform, Eureka, Config and Swagger' {& "$PSScriptRoot/smoke-acceptance.ps1" -Project $Project -BaseUrl $BaseUrl}
 Step 'authenticated user, content, quiz and payment journeys' {& "$PSScriptRoot/smoke-e2e.ps1" -BaseUrl $BaseUrl}
 Step 'Kafka topic contracts and RF=3/min ISR=2' {& "$PSScriptRoot/smoke-kafka.ps1" -Project $Project}
 Step 'file and notification contracts' {& "$PSScriptRoot/smoke-demo-contracts.ps1" -BaseUrl $BaseUrl}
 Step 'dependency outage and recovery' {& "$PSScriptRoot/smoke-resilience.ps1" -Project $Project -BaseUrl $BaseUrl}
 Step 'single broker failure' {& docker @compose stop kafka-3;& docker @compose exec -T kafka-1 /opt/kafka/bin/kafka-topics.sh --bootstrap-server kafka-1:9092 --describe --topic notifications.delivery;& docker @compose start kafka-3;& docker @compose up -d --wait kafka-3}
 $published=& docker @compose port notificator 8088 2>$null
 if($published){throw 'notificator must not expose a host port'}
 Write-Host '[PASS] Lab 4 acceptance suite completed'
} finally {
 $null=New-Item -ItemType Directory "$root/build" -Force
 [ordered]@{project=$Project;baseUrl=$BaseUrl;completedAt=[DateTimeOffset]::UtcNow.ToString('O');status=if($?){'PASS'}else{'FAIL'}}|ConvertTo-Json|Set-Content "$root/build/lab4-acceptance.json"
}
