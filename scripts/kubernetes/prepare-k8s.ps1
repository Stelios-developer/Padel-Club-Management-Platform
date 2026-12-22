$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
& node (Join-Path $projectRoot 'scripts/kubernetes/sync-k8s-config.mjs')
exit $LASTEXITCODE
