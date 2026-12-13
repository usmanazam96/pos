#Requires -Version 7.0
[CmdletBinding()]
param()
$ErrorActionPreference = 'Stop'
$demoRoot = Split-Path $PSScriptRoot -Parent
$processesPath = Join-Path $demoRoot '.tools\local-demo\processes.json'
if (Test-Path -LiteralPath $processesPath) {
  foreach ($entry in (Get-Content -LiteralPath $processesPath -Raw | ConvertFrom-Json)) {
    $process = Get-Process -Id $entry.id -ErrorAction SilentlyContinue
    if ($process -and $process.StartTime.ToUniversalTime().Ticks.ToString() -eq $entry.startedTicks) {
      Stop-Process -Id $entry.id
      Write-Host "Stopped demo $($entry.name)."
    }
  }
  Remove-Item -LiteralPath $processesPath
}
$dockerCommand = Get-Command docker -ErrorAction SilentlyContinue
$docker = if ($dockerCommand) { $dockerCommand.Source } else { 'C:\Program Files\Docker\Docker\resources\bin\docker.exe' }
if (Test-Path -LiteralPath $docker) {
  $existing = & $docker container inspect pos-rnd-local-demo 2>$null
  if ($LASTEXITCODE -eq 0 -and ($existing | ConvertFrom-Json)[0].Config.Labels.'com.pos-rnd.local-demo' -eq 'true') {
    & $docker stop pos-rnd-local-demo | Out-Null
    Write-Host 'Stopped demo database. Saved data is retained.'
  }
}
