# Run from any directory: powershell -ExecutionPolicy Bypass -File .\run.ps1
# Requires Java 25+, Node.js/npm and a running local MySQL server.
# Database settings: backend/src/main/resources/application-local.yml or DB_* env vars.
[CmdletBinding()]
param([switch] $SmokeTest)

$ErrorActionPreference = 'Stop'
$projectRoot = $PSScriptRoot
$keyDirectory = Join-Path $projectRoot 'key'
$backendDirectory = Join-Path $projectRoot 'backend'
$frontendDirectory = Join-Path $projectRoot 'frontend'
$logDirectory = Join-Path $projectRoot '.run'
$processes = @()
$savedEnvironment = @{}
$serversStarted = $false

function Assert-PortFree([int] $Port) {
    $listener = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue
    if ($listener) {
        throw "Port $Port is already in use (PID $($listener[0].OwningProcess)). A server may already be running. Open http://localhost:5173 or press Ctrl+C in the previous run.ps1 terminal before starting again."
    }
}

function Set-RunEnvironment([string] $Name, [string] $Value) {
    $savedEnvironment[$Name] = [Environment]::GetEnvironmentVariable($Name, 'Process')
    [Environment]::SetEnvironmentVariable($Name, $Value, 'Process')
}

function Set-LocalVnPayEnvironment {
    # These files stay Git-ignored. Explicit process environment values take precedence.
    $credentialFiles = @{
        VNPAY_TMN_CODE = 'Vnpay_tmn_code.key'
        VNPAY_HASH_SECRET = 'Vnpay_secret.key'
    }
    foreach ($name in $credentialFiles.Keys) {
        if ([Environment]::GetEnvironmentVariable($name, 'Process')) { continue }
        $path = Join-Path $keyDirectory $credentialFiles[$name]
        if (Test-Path -LiteralPath $path -PathType Leaf) {
            $value = (Get-Content -Raw -LiteralPath $path).Trim()
            if (-not $value) { throw "Local VNPay credential file '$($credentialFiles[$name])' is empty." }
            Set-RunEnvironment $name $value
        }
    }

    if (-not $env:VNPAY_TMN_CODE -or -not $env:VNPAY_HASH_SECRET) {
        Write-Warning 'VNPay is not configured. Supply VNPAY_TMN_CODE/VNPAY_HASH_SECRET or key/Vnpay_tmn_code.key and key/Vnpay_secret.key. Payment requests will return 503 until both credentials are supplied.'
        return
    }
    if ($env:VNPAY_TMN_CODE -cnotmatch '^[A-Za-z0-9]{8}$') {
        throw 'VNPAY_TMN_CODE must contain the 8 alphanumeric characters issued by VNPay.'
    }
    if ($env:VNPAY_HASH_SECRET -match 'change-me') {
        throw 'VNPAY_HASH_SECRET is still a placeholder. Supply the signing secret issued for this terminal.'
    }
    Write-Host 'VNPay merchant credentials loaded (signing secret not displayed).'
}

function Start-DevServer([string] $Name, [string] $Directory, [string] $Command) {
    $stdout = Join-Path $logDirectory "$Name.stdout.log"
    $stderr = Join-Path $logDirectory "$Name.stderr.log"
    $process = Start-Process -FilePath $env:ComSpec -ArgumentList @('/d', '/s', '/c', $Command) `
        -WorkingDirectory $Directory -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput $stdout -RedirectStandardError $stderr
    # Keep the process handle so Windows PowerShell can read ExitCode after exit.
    $null = $process.Handle
    $process | Add-Member -NotePropertyName ServerName -NotePropertyValue $Name
    return $process
}

try {
    foreach ($command in @('java', 'npm.cmd')) {
        if (-not (Get-Command $command -ErrorAction SilentlyContinue)) {
            throw "Required command '$command' was not found in PATH."
        }
    }
    if (-not (Test-Path -LiteralPath (Join-Path $backendDirectory 'mvnw.cmd'))) {
        throw 'Backend Maven wrapper was not found.'
    }
    Assert-PortFree 8080
    Assert-PortFree 5173

    Set-LocalVnPayEnvironment

    $googleCallbackPort = $null
    # Google downloads stay local/Git-ignored; credentials are passed only in child-process environment.
    $googleCredentialFiles = @(
        if (Test-Path -LiteralPath $keyDirectory -PathType Container) {
            Get-ChildItem -LiteralPath $keyDirectory -File -Filter 'client_secret*.json'
        }
    )
    if ($googleCredentialFiles.Count -gt 1) {
        throw 'Multiple Google credential files found. Keep one local web client file or configure GOOGLE_CLIENT_ID/SECRET explicitly.'
    }
    if ($googleCredentialFiles.Count -eq 1 -and -not $env:GOOGLE_CLIENT_ID -and -not $env:GOOGLE_CLIENT_SECRET) {
        try {
            $googleLocalClient = (Get-Content -Raw -LiteralPath $googleCredentialFiles[0].FullName | ConvertFrom-Json).web
        } catch {
            throw 'Cannot parse the local Google credential JSON. Download a valid Web application client file.'
        }
        if (-not $googleLocalClient.client_id -or -not $googleLocalClient.client_secret) {
            throw 'Google credential file must contain a Web application client ID and secret.'
        }
        $preferredRedirect = 'http://localhost:8080/api/v1/login/oauth2/code/google'
        $redirectUris = @($googleLocalClient.redirect_uris | Where-Object { $_ })
        $selectedRedirect = $null
        if ($env:GOOGLE_REDIRECT_URI) {
            $selectedRedirect = $env:GOOGLE_REDIRECT_URI
        } elseif ($redirectUris -contains $preferredRedirect) {
            $selectedRedirect = $preferredRedirect
        } else {
            $selectedRedirect = $redirectUris | Where-Object {
                $_ -match '^http://(localhost|127\.0\.0\.1):(\d+)/api/v1/login/oauth2/code/google$'
            } | Select-Object -First 1
        }
        if (-not $selectedRedirect) {
            Write-Warning "Local Google credential file does not authorize a local callback URI (e.g. $preferredRedirect). Skipping Google OAuth setup."
        } else {
            if ($selectedRedirect -match '^http://(localhost|127\.0\.0\.1):(\d+)/api/v1/login/oauth2/code/google$') {
                $parsedCallbackPort = [int]$Matches[2]
                if ($parsedCallbackPort -ne 8080) {
                    Assert-PortFree $parsedCallbackPort
                    $googleCallbackPort = $parsedCallbackPort
                    Set-RunEnvironment 'GOOGLE_CALLBACK_PORT' "$parsedCallbackPort"
                }
            }
            Set-RunEnvironment 'GOOGLE_CLIENT_ID' $googleLocalClient.client_id
            Set-RunEnvironment 'GOOGLE_CLIENT_SECRET' $googleLocalClient.client_secret
            if (-not $env:GOOGLE_REDIRECT_URI) { Set-RunEnvironment 'GOOGLE_REDIRECT_URI' $selectedRedirect }
            if (-not $env:GOOGLE_LOGIN_ENABLED) { Set-RunEnvironment 'GOOGLE_LOGIN_ENABLED' 'true' }
            Write-Host "Google OAuth configured from key/$($googleCredentialFiles[0].Name) (callback: $selectedRedirect; secret not displayed)."
        }
        $googleLocalClient = $null
    }

    if (-not (Test-Path -LiteralPath (Join-Path $frontendDirectory 'node_modules'))) {
        Write-Host 'Installing frontend dependencies...'
        Push-Location $frontendDirectory
        try {
            & npm.cmd ci
            if ($LASTEXITCODE -ne 0) { throw 'npm ci failed.' }
        } finally {
            Pop-Location
        }
    }

    New-Item -ItemType Directory -Path $logDirectory -Force | Out-Null
    Set-RunEnvironment 'SERVER_PORT' '8080'
    Set-RunEnvironment 'SPRING_PROFILES_ACTIVE' 'local'
    if ($env:VITE_API_BASE_URL) {
        Write-Warning "Ignoring inherited VITE_API_BASE_URL='$($env:VITE_API_BASE_URL)'; local run.ps1 uses the Vite /api/v1 proxy to http://localhost:8080."
    }
    Set-RunEnvironment 'VITE_API_BASE_URL' ''
    if (-not $env:VNPAY_RETURN_URL) {
        Set-RunEnvironment 'VNPAY_RETURN_URL' 'http://localhost:8080/api/v1/payments/vnpay/return'
    }
    if (-not $env:VNPAY_FRONTEND_RETURN_URL) {
        Set-RunEnvironment 'VNPAY_FRONTEND_RETURN_URL' 'http://localhost:5173/payment/result'
    }

    Write-Host 'Starting backend and frontend...'
    $serversStarted = $true
    $processes += Start-DevServer 'backend' $backendDirectory 'mvnw.cmd spring-boot:run'
    $processes += Start-DevServer 'frontend' $frontendDirectory 'npm.cmd run dev -- --port 5173 --strictPort'
    Write-Host "Logs: $logDirectory"
    Write-Host 'Press Ctrl+C to stop both servers.'

    $deadline = [DateTime]::UtcNow.AddMinutes(3)
    $ready = $false
    while ($true) {
        foreach ($process in $processes) {
            $process.Refresh()
            if ($process.HasExited) {
                foreach ($suffix in @('stdout', 'stderr')) {
                    $log = Join-Path $logDirectory "$($process.ServerName).$suffix.log"
                    if (Test-Path -LiteralPath $log) { Get-Content -LiteralPath $log -Tail 25 | Write-Host }
                }
                throw "$($process.ServerName) exited with code $($process.ExitCode). Check the logs in $logDirectory."
            }
        }
        if (-not $ready) {
            $backendListening = Get-NetTCPConnection -LocalPort 8080 -State Listen -ErrorAction SilentlyContinue
            $frontendListening = Get-NetTCPConnection -LocalPort 5173 -State Listen -ErrorAction SilentlyContinue
            if ($backendListening -and $frontendListening) {
                try {
                    $null = Invoke-WebRequest -UseBasicParsing -Uri 'http://localhost:8080/api/v1/facilities' -TimeoutSec 5
                    $null = Invoke-WebRequest -UseBasicParsing -Uri 'http://localhost:5173' -TimeoutSec 5
                } catch {
                    if ([DateTime]::UtcNow -gt $deadline) { throw "Servers opened their ports but HTTP checks failed: $($_.Exception.Message)" }
                    Start-Sleep -Seconds 1
                    continue
                }
                $ready = $true
                Write-Host 'Frontend: http://localhost:5173' -ForegroundColor Green
                Write-Host 'Backend:  http://localhost:8080/api/v1' -ForegroundColor Green
                Write-Host 'Swagger:  http://localhost:8080/api/v1/swagger-ui.html'
                if ($googleCallbackPort) {
                    Write-Host "OAuth CB: http://localhost:$googleCallbackPort/api/v1/login/oauth2/code/google"
                }
                if ($SmokeTest) {
                    Write-Host 'Smoke test passed: frontend and backend returned successful HTTP responses.' -ForegroundColor Green
                    break
                }
            } elseif ([DateTime]::UtcNow -gt $deadline) {
                throw "Servers did not start within 3 minutes. Check MySQL, Java 25 and logs in $logDirectory."
            }
        }
        Start-Sleep -Seconds 1
    }
} finally {
    foreach ($process in $processes) {
        $process.Refresh()
        if (-not $process.HasExited) {
            # Stop the shell and its Maven/Java or npm/Node child processes.
            try {
                # Cleanup failures must not hide the original startup error.
                & taskkill.exe /PID $process.Id /T /F 2>$null | Out-Null
            } catch {
                Write-Warning "Could not stop $($process.ServerName) (PID $($process.Id)): $($_.Exception.Message)"
            }
        }
    }
    if ($serversStarted) {
        $cleanupPorts = @(8080, 5173)
        if ($googleCallbackPort) { $cleanupPorts += $googleCallbackPort }
        foreach ($port in $cleanupPorts) {
            $listeners = Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue
            if ($listeners) {
                foreach ($listenerPid in ($listeners | Select-Object -ExpandProperty OwningProcess -Unique)) {
                    if ($listenerPid -gt 0) {
                        & taskkill.exe /PID $listenerPid /T /F 2>$null | Out-Null
                    }
                }
            }
        }
    }
    foreach ($name in $savedEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $savedEnvironment[$name], 'Process')
    }
}
