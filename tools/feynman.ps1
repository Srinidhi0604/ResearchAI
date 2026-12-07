$projectDir=Split-Path -Parent $PSScriptRoot
$env:FEYNMAN_TELEMETRY='off'
$env:FEYNMAN_HOME=Join-Path $projectDir 'data\feynman-home'
& (Join-Path $projectDir 'tools\feynman-runtime\node_modules\node\bin\node.exe') (Join-Path $projectDir 'tools\feynman\node_modules\@companion-ai\feynman\bin\feynman.js') @args
exit $LASTEXITCODE
