# Public login only: smoke tests exercise the same JWT boundary as real clients.
function Get-SmokeHeaders {
    param(
        [string]$BaseUrl,
        [string]$Email = 'demo@erudit.local',
        [string]$Password = 'password',
        [int]$Attempts = 60
    )
    for ($attempt = 0; $attempt -lt $Attempts; $attempt++) {
        try {
            $token = Invoke-RestMethod "$BaseUrl/api/v1/auth/login" -Method Post `
                -ContentType 'application/json' -Body (@{email=$Email;password=$Password}|ConvertTo-Json -Compress) -TimeoutSec 5
            if (-not $token.accessToken -or $token.tokenType -ne 'Bearer') {
                throw 'Login returned an invalid token response'
            }
            return @{
                Authorization = "Bearer $($token.accessToken)"
                'X-Request-ID' = 'smoke-' + [guid]::NewGuid()
            }
        } catch {
            if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -in @(400,401,403)) {
                throw 'Smoke login rejected; check fixture credentials'
            }
            if ($attempt -eq $Attempts - 1) { throw 'Public login did not become ready' }
            Start-Sleep -Seconds 2
        }
    }
}
