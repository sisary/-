param(
    [switch]$PublicDemo,
    [switch]$MySql,
    [System.Net.IPAddress]$LanAddress
)

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot

$localJdk = 'D:\PyCharm 2025.1\jbr'
if (-not $env:JAVA_HOME -and (Test-Path -LiteralPath "$localJdk\bin\javac.exe")) {
    $env:JAVA_HOME = $localJdk
}
$java = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin\java.exe' } else { 'java.exe' }
$localMaven = '.tools\apache-maven-3.9.9\bin\mvn.cmd'
$maven = if (Test-Path -LiteralPath $localMaven) { $localMaven } else { 'mvn.cmd' }
$jar = 'target\campus-events-1.3.0.jar'

if ($PublicDemo -and $LanAddress) { throw 'Use -PublicDemo or -LanAddress separately.' }
if ($PublicDemo) {
    $port = 18480
    $url = "http://127.0.0.1:$port"
    $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $port)
    try {
        $listener.Start()
    } catch {
        throw "Port $port is already in use. Stop the running public demo before starting another one."
    } finally {
        $listener.Stop()
    }
}
if ($MySql) {
    if ($PublicDemo -and -not $env:CAMPUS_PUBLIC_DB_URL) {
        $name = (Read-Host 'Public MySQL database name [campus_events_public]').Trim()
        if (-not $name) { $name = 'campus_events_public' }
        if ($name -notmatch '^[A-Za-z0-9_-]+$') {
            throw 'Enter a simple database name or set CAMPUS_PUBLIC_DB_URL to the complete JDBC URL.'
        }
        $env:CAMPUS_PUBLIC_DB_URL = "jdbc:mysql://localhost:3306/${name}?connectionTimeZone=Asia/Shanghai"
    }
    if ($PublicDemo -and ($env:CAMPUS_PUBLIC_DB_URL -notmatch '^jdbc:mysql://[^/]+/[^?]+')) {
        throw 'Set CAMPUS_PUBLIC_DB_URL to the JDBC URL of a dedicated public-demo MySQL database.'
    }
    if (-not $env:CAMPUS_DB_USER) {
        $defaultUser = if ($PublicDemo) { 'campus_public' } else { 'campus_app' }
        $user = (Read-Host "MySQL user [$defaultUser]").Trim()
        $env:CAMPUS_DB_USER = if ($user) { $user } else { $defaultUser }
    }
    if (-not $env:CAMPUS_DB_PASSWORD) {
        $secret = Read-Host "MySQL password for $env:CAMPUS_DB_USER" -AsSecureString
        try {
            if ($secret.Length -eq 0) { throw 'Enter the password for the MySQL account.' }
            $env:CAMPUS_DB_PASSWORD = [Net.NetworkCredential]::new('', $secret).Password
        } finally {
            $secret.Dispose()
        }
    }
}

if (-not (Test-Path -LiteralPath $jar)) {
    npm.cmd --prefix frontend ci
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    npm.cmd --prefix frontend run build
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
    & $maven '-Dmaven.repo.local=.tools/m2' package
    if ($LASTEXITCODE) { exit $LASTEXITCODE }
}

$javaArgs = @('-jar', $jar)
if ($MySql) { $javaArgs += '--spring.profiles.active=mysql' }

if ($PublicDemo) {
    $ngrok = if (Test-Path -LiteralPath 'D:\ngrok\ngrok.exe') {
        'D:\ngrok\ngrok.exe'
    } else {
        (Get-Command ngrok.exe).Source
    }
    $javaArgs += @(
        '--server.address=127.0.0.1',
        "--server.port=$port",
        '--app.seed=true',
        '--app.showcase=true',
        '--server.servlet.session.cookie.secure=true'
    )
    if ($MySql) {
        $javaArgs += '--spring.datasource.url=${CAMPUS_PUBLIC_DB_URL}'
        $database = 'the configured public-demo MySQL database'
    } else {
        $javaArgs += @(
            '--spring.profiles.active=default',
            '--spring.datasource.url=jdbc:h2:file:./data/public-demo;MODE=MySQL;DATABASE_TO_LOWER=TRUE;WRITE_DELAY=0',
            '--spring.datasource.username=sa',
            '--spring.datasource.password=',
            '--app.redis=false'
        )
        $database = 'data/public-demo.mv.db'
    }
    $app = Start-Process $java -ArgumentList $javaArgs -WindowStyle Hidden -PassThru `
        -RedirectStandardOutput 'public-demo.log' -RedirectStandardError 'public-demo-error.log'
    try {
        $ready = $false
        for ($attempt = 0; $attempt -lt 60 -and -not $app.HasExited; $attempt++) {
            try {
                $ready = (Invoke-RestMethod "$url/api/auth/options" -TimeoutSec 2).demoAccounts
                if ($ready) { break }
            } catch {
                Start-Sleep -Milliseconds 500
            }
        }
        if (-not $ready) { throw 'Public demo did not start. Check public-demo.log and public-demo-error.log.' }
        Write-Host "Public demo data is stored in $database."
        Write-Host 'Share the HTTPS URL shown by ngrok below. Press Ctrl+C to stop.'
        & $ngrok http $url --log=stdout --inspect=false
        exit $LASTEXITCODE
    } finally {
        if (-not $app.HasExited) { Stop-Process -InputObject $app }
    }
} elseif ($LanAddress) {
    & $java @javaArgs "--server.address=$LanAddress"
} else {
    & $java @javaArgs
}
exit $LASTEXITCODE
