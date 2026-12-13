#Requires -Version 7.0
[CmdletBinding()]
param([switch]$SkipBuild)
$ErrorActionPreference = 'Stop'
$demoRoot = Split-Path $PSScriptRoot -Parent
$demoDir = Join-Path $demoRoot '.tools\local-demo'
$containerName = 'pos-rnd-local-demo'
$dockerCommand = Get-Command docker -ErrorAction SilentlyContinue
$docker = if ($dockerCommand) { $dockerCommand.Source } else { 'C:\Program Files\Docker\Docker\resources\bin\docker.exe' }
if (!(Test-Path -LiteralPath $docker)) { throw 'Install/start Docker Desktop with Linux containers first.' }
& $docker info --format '{{.ServerVersion}}' *> $null
if ($LASTEXITCODE -ne 0) { throw 'Start Docker Desktop with Linux containers, then run this script again.' }
$jdk = Get-ChildItem (Join-Path $demoRoot '.tools\java25') -Directory -ErrorAction SilentlyContinue | Select-Object -First 1
if ($jdk) { $env:JAVA_HOME = $jdk.FullName }
if (!$env:JAVA_HOME -or !(Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) { throw 'Set JAVA_HOME to a Java 25 JDK first.' }
$java = Join-Path $env:JAVA_HOME 'bin\java.exe'
$env:Path = "$(Join-Path $env:JAVA_HOME 'bin');$env:Path"
$version = & $java -version 2>&1 | Out-String
if ($version -notmatch 'version "25[.\"]') { throw 'This backend requires Java 25. Set JAVA_HOME to a Java 25 JDK.' }
New-Item -ItemType Directory -Path $demoDir -Force | Out-Null
$settingsPath = Join-Path $demoDir 'settings.json'
if (!(Test-Path -LiteralPath $settingsPath)) {
  [ordered]@{ username = 'demo@pos.local'; password = [Guid]::NewGuid().ToString('N');
    databasePassword = [Guid]::NewGuid().ToString('N'); tlsPassword = [Guid]::NewGuid().ToString('N');
    userId = [Guid]::NewGuid().ToString(); businessId = [Guid]::NewGuid().ToString();
    branchId = [Guid]::NewGuid().ToString(); roleId = [Guid]::NewGuid().ToString(); grantId = [Guid]::NewGuid().ToString()
  } | ConvertTo-Json | Set-Content -LiteralPath $settingsPath
}
$settings = Get-Content -LiteralPath $settingsPath -Raw | ConvertFrom-Json
$processesPath = Join-Path $demoDir 'processes.json'
if (Test-Path -LiteralPath $processesPath) {
  $running = Get-Content -LiteralPath $processesPath -Raw | ConvertFrom-Json
  foreach ($entry in $running) {
    $process = Get-Process -Id $entry.id -ErrorAction SilentlyContinue
    if ($process -and $process.StartTime.ToUniversalTime().Ticks.ToString() -eq $entry.startedTicks) {
      throw 'A demo process is already running. Use scripts\stop-local-demo.ps1 before starting again.'
    }
  }
}
foreach ($port in @(8080, 5173)) {
  if (Get-NetTCPConnection -LocalPort $port -State Listen -ErrorAction SilentlyContinue) { throw "Port $port is in use. Stop that service before running the demo." }
}
Push-Location $demoRoot
try {
  if (!$SkipBuild) {
    Write-Host 'Building backend (logs: .tools/local-demo/build.log)...'
    & mvn -pl backend -DskipTests package *> (Join-Path $demoDir 'build.log')
    if ($LASTEXITCODE -ne 0) { throw 'Backend build failed. See .tools/local-demo/build.log.' }
  }
  $builtJar = Join-Path $demoRoot 'backend\target\backend-0.1.0-SNAPSHOT.jar'
  if (!(Test-Path -LiteralPath $builtJar)) { throw 'Backend jar missing. Run without -SkipBuild.' }
  # Run a copy so Windows does not lock Maven's output during later builds.
  $jar = Join-Path $demoDir 'backend.jar'
  Copy-Item -LiteralPath $builtJar -Destination $jar -Force
  if (!(Test-Path (Join-Path $demoRoot 'frontend\node_modules\vite\bin\vite.js'))) {
    & npm --prefix frontend ci --registry=https://registry.npmjs.org
    if ($LASTEXITCODE -ne 0) { throw 'Frontend dependency installation failed.' }
  }
  $pfx = Join-Path $demoDir 'localhost.p12'
  if (!(Test-Path -LiteralPath $pfx)) {
    & (Join-Path $env:JAVA_HOME 'bin\keytool.exe') -genkeypair -alias localhost -keyalg RSA -keysize 2048 -validity 365 `
      -dname 'CN=localhost' -ext 'SAN=dns:localhost,ip:127.0.0.1,ip:::1' -storetype PKCS12 `
      -keystore $pfx -storepass $settings.tlsPassword -keypass $settings.tlsPassword *> (Join-Path $demoDir 'certificate.log')
    if ($LASTEXITCODE -ne 0) { throw 'Certificate creation failed. See .tools/local-demo/certificate.log.' }
  }
  $existing = & $docker container inspect $containerName 2>$null
  if ($LASTEXITCODE -eq 0) {
    $container = ($existing | ConvertFrom-Json)[0]
    if ($container.Config.Labels.'com.pos-rnd.local-demo' -ne 'true') { throw 'The demo container name is owned by another container. No changes were made to it.' }
    & $docker start $containerName | Out-Null
  } else {
    Write-Host 'Creating dedicated local demo PostgreSQL on 127.0.0.1:55432...'
    & $docker run --detach --name $containerName --label com.pos-rnd.local-demo=true `
      --publish 127.0.0.1:55432:5432 --env POSTGRES_DB=pos_demo --env POSTGRES_USER=pos_demo `
      --env "POSTGRES_PASSWORD=$($settings.databasePassword)" --volume pos-rnd-local-demo-data:/var/lib/postgresql/data postgres:17.6 | Out-Null
  }
  if ($LASTEXITCODE -ne 0) { throw 'Could not start demo PostgreSQL.' }
  $databaseReady = $false
  for ($attempt = 0; $attempt -lt 60; $attempt++) {
    & $docker exec $containerName pg_isready -U pos_demo -d pos_demo *> $null
    if ($LASTEXITCODE -eq 0) { $databaseReady = $true; break }
    Start-Sleep -Seconds 1
  }
  if (!$databaseReady) { throw 'Demo PostgreSQL did not become ready.' }
  $env:POS_DATABASE_URL = 'jdbc:postgresql://127.0.0.1:55432/pos_demo'
  $env:POS_DATABASE_USERNAME = 'pos_demo'
  $env:POS_DATABASE_PASSWORD = $settings.databasePassword
  $env:SERVER_ADDRESS = '127.0.0.1'
  $env:SERVER_SSL_ENABLED = 'true'
  $env:SERVER_SSL_KEY_STORE = ([Uri]$pfx).AbsoluteUri
  $env:SERVER_SSL_KEY_STORE_TYPE = 'PKCS12'
  $env:SERVER_SSL_KEY_STORE_PASSWORD = $settings.tlsPassword
  $env:POS_DEV_TLS_PFX = $pfx
  $env:POS_DEV_TLS_PASSWORD = $settings.tlsPassword
  $backend = Start-Process -FilePath $java -ArgumentList @('-jar', ('"{0}"' -f $jar)) -WorkingDirectory $demoRoot -WindowStyle Hidden `
    -RedirectStandardOutput (Join-Path $demoDir 'backend.log') -RedirectStandardError (Join-Path $demoDir 'backend-error.log') -PassThru
  $processes = @([ordered]@{ id = $backend.Id; startedTicks = $backend.StartTime.ToUniversalTime().Ticks.ToString(); name = 'backend' })
  $processes | ConvertTo-Json -AsArray | Set-Content -LiteralPath $processesPath
  $backendReady = $false
  for ($attempt = 0; $attempt -lt 90; $attempt++) {
    if ($backend.HasExited) { throw 'Backend exited. See .tools/local-demo/backend.log and backend-error.log.' }
    try {
      $null = Invoke-RestMethod -Uri 'https://127.0.0.1:8080/api/v1/browser/csrf' -SkipCertificateCheck -TimeoutSec 2
      $backendReady = $true; break
    } catch { Start-Sleep -Seconds 1 }
  }
  if (!$backendReady) { throw 'Backend startup timed out. See .tools/local-demo/backend.log.' }
  # Seed only this launcher-owned demo database, after Flyway; never production migrations.
  # UUIDs/passwords are launcher-generated. psql literals safely quote their values.
  $seed = @'
\set ON_ERROR_STOP on
begin;
create extension if not exists pgcrypto;
insert into business values (:'business','Demo Shop') on conflict (id) do nothing;
insert into branch values (:'branch',:'business','Main Branch') on conflict (id) do nothing;
insert into app_user values (:'user',:'username','Demo Operator',crypt(:'password',gen_salt('bf',12)),true) on conflict (id) do nothing;
insert into app_user_business values (:'user',:'business',0) on conflict do nothing;
insert into app_user_branch values (:'user',:'branch') on conflict do nothing;
insert into access_role values (:'role',:'business','Local demo operator',true,0) on conflict (id) do nothing;
insert into access_role_permission select :'role'::uuid,code from access_permission where code in
 ('catalog.read','catalog.manage','catalog.units.manage','catalog.history.read','barcode.read','barcode.manage','pricing.read','pricing.manage','pricing.simulate') on conflict do nothing;
insert into user_role_grant values (:'grant',:'user',:'role','ORGANIZATION',null,current_timestamp,null,null,'Local demo setup',0) on conflict (id) do nothing;
commit;
'@
  $seed | & $docker exec --interactive $containerName psql -U pos_demo -d pos_demo `
    -v "business=$($settings.businessId)" -v "branch=$($settings.branchId)" -v "user=$($settings.userId)" `
    -v "role=$($settings.roleId)" -v "grant=$($settings.grantId)" -v "username=$($settings.username)" -v "password=$($settings.password)" *> (Join-Path $demoDir 'seed.log')
  if ($LASTEXITCODE -ne 0) { throw 'Demo account setup failed. See .tools/local-demo/seed.log.' }
  $node = (Get-Command node).Source
  $vitePath = Join-Path $demoRoot 'frontend\node_modules\vite\bin\vite.js'
  $frontend = Start-Process -FilePath $node -ArgumentList @(('"{0}"' -f $vitePath), '--config', 'vite.config.ts') -WorkingDirectory (Join-Path $demoRoot 'frontend') -WindowStyle Hidden `
    -RedirectStandardOutput (Join-Path $demoDir 'frontend.log') -RedirectStandardError (Join-Path $demoDir 'frontend-error.log') -PassThru
  $processes += [ordered]@{ id = $frontend.Id; startedTicks = $frontend.StartTime.ToUniversalTime().Ticks.ToString(); name = 'frontend' }
  $processes | ConvertTo-Json -AsArray | Set-Content -LiteralPath $processesPath
  $frontendReady = $false
  for ($attempt = 0; $attempt -lt 30; $attempt++) {
    if ($frontend.HasExited) { throw 'Frontend exited. See .tools/local-demo/frontend-error.log.' }
    try {
      $null = Invoke-WebRequest -Uri 'https://localhost:5173/app/sign-in' -SkipCertificateCheck -TimeoutSec 2
      $frontendReady = $true; break
    } catch { Start-Sleep -Seconds 1 }
  }
  if (!$frontendReady) { throw 'Frontend startup timed out. See .tools/local-demo/frontend.log.' }
  Write-Host "`nOpen: https://localhost:5173/app/sign-in"
  Write-Host 'Accept the localhost self-signed certificate warning for this local demo.'
  Write-Host "Username: $($settings.username)"
  Write-Host "Password: $($settings.password)"
  Write-Host 'Select Demo Shop / Main Branch, then open Catalog.'
  Write-Host 'Stop: .\scripts\stop-local-demo.ps1'
} finally { Pop-Location }
