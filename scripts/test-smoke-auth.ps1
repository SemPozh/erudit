$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'smoke-auth.ps1')
$script:calls=0
$script:mode='success'
$script:delays=0
function Start-Sleep { param([int]$Seconds) $script:delays++ }
function Invoke-RestMethod {
    param($Uri,$Method,$ContentType,$Body,$TimeoutSec)
    $script:calls++
    if($Uri -ne 'http://localhost:18089/api/v1/auth/login' -or $Method -ne 'Post') { throw 'Incorrect login route' }
    $request=$Body|ConvertFrom-Json
    if($request.email -ne 'demo@erudit.local' -or $request.password -ne 'password') { throw 'Incorrect login body' }
    if($script:mode -eq 'denied') {
        $error=[InvalidOperationException]::new('Unauthorized')
        $error|Add-Member -NotePropertyName Response -NotePropertyValue @{StatusCode=401}
        throw $error
    }
    if($script:mode -eq 'transient' -and $script:calls -eq 1) { throw 'Service not discovered' }
    if($script:mode -eq 'invalid') { return @{tokenType='Bearer'} }
    return @{accessToken='fixture-token';tokenType='Bearer'}
}
$headers=Get-SmokeHeaders -BaseUrl 'http://localhost:18089'
if($headers.Authorization -ne 'Bearer fixture-token' -or -not $headers['X-Request-ID']) { throw 'Missing bearer/request ID' }
if($headers.ContainsKey('X-User-Id')) { throw 'Smoke must not impersonate users through a header' }
$script:mode='transient';$script:calls=0;$script:delays=0
$null=Get-SmokeHeaders -BaseUrl 'http://localhost:18089' -Attempts 2
if($script:calls -ne 2 -or $script:delays -ne 1) { throw 'Discovery retry failed' }
$script:mode='denied';$script:calls=0
$rejected=$false
try { $null=Get-SmokeHeaders -BaseUrl 'http://localhost:18089' -Attempts 3 }
catch { $rejected=$_.Exception.Message -eq 'Smoke login rejected; check fixture credentials' }
if(-not $rejected -or $script:calls -ne 1) { throw 'Bad credentials must fail immediately' }
$script:mode='invalid';$script:calls=0
$rejected=$false
try { $null=Get-SmokeHeaders -BaseUrl 'http://localhost:18089' -Attempts 2 }
catch { $rejected=$_.Exception.Message -eq 'Public login did not become ready' }
if(-not $rejected -or $script:calls -ne 2) { throw 'Malformed login must not authorize requests' }
foreach($scriptFile in (Get-ChildItem $PSScriptRoot -Filter '*.ps1')) {
    $tokens=$null;$parseErrors=$null
    $null=[Management.Automation.Language.Parser]::ParseFile($scriptFile.FullName,[ref]$tokens,[ref]$parseErrors)
    if($parseErrors.Count) { throw "PowerShell parse errors in $($scriptFile.Name): $parseErrors" }
}
Write-Output 'Smoke authentication tests passed: bearer headers, no impersonation, transient retry, rejection, malformed response and script syntax.'
