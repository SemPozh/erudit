# Run the real platform smoke against deterministic Docker/HTTP command doubles.
# No containers, network requests or real project volumes are touched.
$ErrorActionPreference='Stop'
$global:platformSmokeTestServices=@('config-server','discovery-server','gateway','user-service','content-service',
    'quiz-service','event-receiver','ai-platform','notificator','payment-service','admin-service',
    'content-postgres','user-postgres','quiz-postgres','payment-postgres','admin-postgres',
    'notification-postgres','event-postgres','event-clickhouse','file-service','file-postgres','ai-postgres','minio','kafka-1','kafka-2','kafka-3')
$global:platformSmokeTestScenario='valid'
$global:platformSmokeTestCommands=[Collections.Generic.List[string]]::new()
$global:platformSmokeTestLoginCalls=0
$global:platformSmokeTestUserCalls=0
function docker {
    param([Parameter(ValueFromRemainingArguments=$true)][string[]]$Arguments)
    $global:LASTEXITCODE=0
    $global:platformSmokeTestCommands.Add($Arguments -join ' ')
    switch($Arguments[0]) {
        compose { return }
        ps {
            if($global:platformSmokeTestScenario -eq 'missing-container') { return $global:platformSmokeTestServices[0..24] }
            return $global:platformSmokeTestServices
        }
        inspect {
            $service=$Arguments[1];$format=$Arguments[3]
            if($format -match 'Labels') { return $service }
            if($format -match 'Health') {
                if($global:platformSmokeTestScenario -eq 'unhealthy' -and $service -eq 'user-service') { return 'unhealthy' }
                return 'healthy'
            }
            if($format -match 'PortBindings') {
                if($global:platformSmokeTestScenario -eq 'database-port' -and $service -eq 'user-postgres') { return '{"5432/tcp":[{"HostPort":"15432"}]}' }
                if($global:platformSmokeTestScenario -eq 'wrong-eureka-port' -and $service -eq 'discovery-server') { return '{"9999/tcp":[{"HostPort":"8761"}]}' }
                if($global:platformSmokeTestScenario -eq 'extra-gateway-port' -and $service -eq 'gateway') { return '{"8080/tcp":[],"9999/tcp":[]}' }
                if($service -eq 'gateway') { return '{"8080/tcp":[{"HostPort":"18090"}]}' }
                if($service -eq 'discovery-server') { return '{"8761/tcp":[{"HostPort":"8761"}]}' }
                if($global:platformSmokeTestScenario -eq 'null-bindings') { return 'null' }
                return '{}'
            }
        }
    }
    throw "Unexpected Docker command in local test: $Arguments"
}
function Invoke-RestMethod {
    param($Uri,$Method,$ContentType,$Body,$TimeoutSec,$Headers)
    if($Uri -eq 'http://localhost:18090/api/v1/auth/login') {
        $global:platformSmokeTestLoginCalls++
        return @{accessToken='local-test-token';tokenType='Bearer'}
    }
    if($Uri -eq 'http://localhost:18090/api/v1/users') {
        $global:platformSmokeTestUserCalls++
        if($Headers.Authorization -ne 'Bearer local-test-token') { throw 'User probe is missing JWT' }
        return ,@(@{id='00000000-0000-0000-0000-000000000001'})
    }
    throw "Unexpected HTTP request in local test: $Uri"
}
foreach($scenario in @('valid','null-bindings','database-port','wrong-eureka-port','extra-gateway-port','unhealthy','missing-container')) {
    $global:platformSmokeTestScenario=$scenario;$global:platformSmokeTestCommands.Clear();$global:platformSmokeTestLoginCalls=0;$global:platformSmokeTestUserCalls=0
    $previousPort=$env:GATEWAY_PORT
    $env:GATEWAY_PORT='local-test-sentinel'
    $failure=$null
    try { & (Join-Path $PSScriptRoot 'smoke-platform.ps1') -ImageProject 'erudit-demo-test' }
    catch { $failure=$_.Exception.Message }
    finally {
        $restored=$env:GATEWAY_PORT -eq 'local-test-sentinel'
        $env:GATEWAY_PORT=$previousPort
        if(-not $restored) { throw "Smoke did not restore GATEWAY_PORT; original failure: $failure" }
    }
    if($scenario -in @('valid','null-bindings')) {
        if($failure) { throw "$scenario unexpectedly failed: $failure" }
        if($global:platformSmokeTestLoginCalls -ne 1 -or $global:platformSmokeTestUserCalls -ne 1) { throw 'Authenticated restart probe was not executed' }
        if(-not @($global:platformSmokeTestCommands|Where-Object {$_ -match ' restart user-service$'}).Count) { throw 'Restart was not tested' }
    } else {
        $expected=switch($scenario) {
            'unhealthy' { 'user-service is unhealthy' }
            'missing-container' { 'Expected 12 applications, 11 stores and 3 Kafka brokers' }
            default { 'Unexpected public ports:' }
        }
        if(-not $failure -or -not $failure.StartsWith($expected)) { throw "$scenario did not reject correctly: $failure" }
    }
    if(-not @($global:platformSmokeTestCommands|Where-Object {$_ -match ' down --volumes --remove-orphans$'}).Count) { throw 'Disposable project cleanup was not called' }
    Write-Output "[PASS] platform smoke: $scenario"
}
