param(
    [string]$Path = (Join-Path $PSScriptRoot '../../.env'),
    [ValidateRange(1024, 65535)] [int]$Port = 18080
)

$ErrorActionPreference = 'Stop'
$jar = Join-Path $PSScriptRoot '../jingjia-server/target/jingjia-server-1.0.0-SNAPSHOT.jar'
if (Test-Path -LiteralPath $Path) { throw 'The env file already exists. Keep it for its existing volumes.' }
if (-not (Test-Path -LiteralPath $jar)) { throw 'Package the backend with Maven first.' }

function New-HexSecret([int]$Size) {
    $bytes = [byte[]]::new($Size)
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) } finally { $generator.Dispose() }
    return [BitConverter]::ToString($bytes).Replace('-', '').ToLowerInvariant()
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$temporaryStub = [System.IO.Path]::GetTempFileName()
$temporaryJar = $temporaryStub + '.jar'
$demoPassword = New-HexSecret 12
try {
    $archive = [System.IO.Compression.ZipFile]::OpenRead($jar)
    try {
        $entry = $archive.Entries | Where-Object { $_.FullName -match '^BOOT-INF/lib/spring-security-crypto-[^/]+\.jar$' }
        if (@($entry).Count -ne 1) { throw 'Expected one Spring Security crypto jar in the application artifact.' }
        [System.IO.Compression.ZipFileExtensions]::ExtractToFile($entry, $temporaryJar)
    } finally { $archive.Dispose() }

    $java = 'java'
    if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin/java.exe'))) {
        $java = Join-Path $env:JAVA_HOME 'bin/java.exe'
    }
    $hash = $demoPassword | & $java -cp $temporaryJar (Join-Path $PSScriptRoot 'SeedPasswordHash.java')
    if ($LASTEXITCODE -ne 0 -or $hash -cnotmatch '^\$2[aby]\$10\$[./A-Za-z0-9]{53}$') {
        throw 'Unable to generate a valid BCrypt seed password hash.'
    }
} finally {
    if (Test-Path -LiteralPath $temporaryJar) { Remove-Item -LiteralPath $temporaryJar }
    Remove-Item -LiteralPath $temporaryStub
}

$content = @(
    "APP_HTTP_PORT=$Port"
    "MYSQL_ROOT_PASSWORD=$(New-HexSecret 32)"
    "DB_NAME=jingjia_demo"
    "DB_USERNAME=jingjia_app"
    "DB_PASSWORD=$(New-HexSecret 32)"
    "JWT_SECRET=$(New-HexSecret 32)"
    "SEED_PASSWORD_HASH='$hash'"
    "JINGJIA_DEMO_PASSWORD=$demoPassword"
    "JINGJIA_BOOKING_AI_ENABLED=false"
    "JINGJIA_QUOTE_AI_ENABLED=false"
    "JINGJIA_EMBEDDING_ENABLED=false"
    "MODEL_BASE_URL="
    "MODEL_NAME=deepseek-chat"
    "MODEL_API_KEY="
    "EMBEDDING_BASE_URL="
    "EMBEDDING_MODEL="
    "EMBEDDING_API_KEY="
)
New-Item -ItemType File -Path $Path -Value ($content -join "`n") | Out-Null
Write-Output "Created $Path."
Write-Output "Demo accounts (same password: JINGJIA_DEMO_PASSWORD):"
Write-Output "  admin1    (ADMIN, admin-web only)"
Write-Output "  employer1 (EMPLOYER, mini-program)"
Write-Output "  employer2 (EMPLOYER, mini-program)"
Write-Output "  cleaner1  (CLEANER, mini-program)"
Write-Output "  cleaner2  (CLEANER, mini-program)"
Write-Output "JINGJIA_DEMO_PASSWORD=$demoPassword"
