param([string]$Model='nvidia/nemotron-3.5-super-vl:free')
$ErrorActionPreference='Stop'
$projectDir=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectDir
if([string]::IsNullOrWhiteSpace($env:OPENROUTER_API_KEY)){throw 'Set OPENROUTER_API_KEY in this PowerShell session first. Get a key at https://openrouter.ai/settings/keys.'}
if($Model -ne 'openrouter/free' -and -not $Model.EndsWith(':free')){throw 'Choose an OpenRouter free model (a :free ID or openrouter/free).'}
& (Join-Path $PSScriptRoot 'setup-openrouter.ps1')
$env:OPENROUTER_MODEL=$Model
$env:FEYNMAN_TELEMETRY='off'
$env:FEYNMAN_HOME=Join-Path $projectDir 'data\feynman-home'
& java -jar (Join-Path $projectDir 'target\literature-review-0.1.0.jar')
