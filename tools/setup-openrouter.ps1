$ErrorActionPreference='Stop'
$projectDir=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectDir
$node=Join-Path $projectDir 'tools\feynman-runtime\node_modules\node\bin\node.exe'
$cli=Join-Path $projectDir 'tools\feynman\node_modules\@companion-ai\feynman\bin\feynman.js'
if(-not(Test-Path -LiteralPath $node)){
    npm install --prefix tools/feynman-runtime node@22.22.0 --no-audit --no-fund
    if($LASTEXITCODE -ne 0){throw 'Node runtime installation failed'}
}
if(-not(Test-Path -LiteralPath $cli)){
    $npmDir=Split-Path -Parent (Get-Command npm.cmd).Source
    $npmCli=Join-Path $npmDir 'node_modules\npm\bin\npm-cli.js'
    & $node $npmCli install --prefix tools/feynman @companion-ai/feynman@0.5.80 --ignore-scripts --no-audit --no-fund
    if($LASTEXITCODE -ne 0){throw 'Feynman installation failed'}
}
$agentDir=Join-Path $projectDir 'data\feynman-home\.feynman\agent'
New-Item -ItemType Directory -Force $agentDir | Out-Null
$modelFile=Join-Path $agentDir 'models.json'
$models=if(Test-Path -LiteralPath $modelFile){Get-Content -LiteralPath $modelFile -Raw | ConvertFrom-Json}else{[pscustomobject]@{providers=[pscustomobject]@{}}}
$router=[pscustomobject]@{
    baseUrl='https://openrouter.ai/api/v1'
    api='openai-completions'
    apiKey='$OPENROUTER_API_KEY'
    models=@([pscustomobject]@{
        id='nvidia/nemotron-3.5-super-vl:free'
        name='Nemotron 3.5 Super VL (OpenRouter free)'
        reasoning=$true
        input=@('text')
        contextWindow=1000000
        maxTokens=4096
        cost=[pscustomobject]@{input=0;output=0;cacheRead=0;cacheWrite=0}
    })
}
$models.providers | Add-Member -NotePropertyName openrouter -NotePropertyValue $router -Force
$models | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath $modelFile -Encoding utf8
New-Item -ItemType Directory -Force data | Out-Null
@('provider=openrouter','model=nvidia/nemotron-3.5-super-vl:free') | Set-Content -LiteralPath 'data\ai.properties' -Encoding ascii
Write-Output 'OpenRouter model configured for Feynman. Set OPENROUTER_API_KEY, then run tools/start-openrouter.ps1.'
