$ErrorActionPreference='Stop'
$projectDir=Split-Path -Parent $PSScriptRoot
Set-Location -LiteralPath $projectDir
npm install --prefix tools/feynman-runtime node@22.22.0 --no-audit --no-fund
if($LASTEXITCODE -ne 0){throw 'Node runtime installation failed'}
$npmDir=Split-Path -Parent (Get-Command npm.cmd).Source
$npmCli=Join-Path $npmDir 'node_modules\npm\bin\npm-cli.js'
& (Join-Path $projectDir 'tools\feynman-runtime\node_modules\node\bin\node.exe') $npmCli install --prefix tools/feynman @companion-ai/feynman@0.5.80 --ignore-scripts --no-audit --no-fund
if($LASTEXITCODE -ne 0){throw 'Feynman installation failed'}
python tools/install_ollama_runtime.py
if($LASTEXITCODE -ne 0){throw 'Ollama runtime installation failed'}
$env:OLLAMA_HOST='127.0.0.1:11434'
$env:OLLAMA_VULKAN='1'
$env:OLLAMA_NO_CLOUD='true'
$env:OLLAMA_MODELS=Join-Path $projectDir 'data\ollama-models'
New-Item -ItemType Directory -Force data | Out-Null
try{Invoke-RestMethod 'http://127.0.0.1:11434/api/tags' -TimeoutSec 2 | Out-Null}catch{
    Start-Process -FilePath (Join-Path $projectDir 'tools\ollama\ollama.exe') -ArgumentList 'serve' -WindowStyle Hidden -RedirectStandardOutput (Join-Path $projectDir 'data\ollama.log') -RedirectStandardError (Join-Path $projectDir 'data\ollama-errors.log')
    Start-Sleep -Seconds 3
}
& (Join-Path $projectDir 'tools\ollama\ollama.exe') pull qwen3:0.6b
if($LASTEXITCODE -ne 0){throw 'Model download failed; rerun to resume'}
python tools/activate_local_model.py
if($LASTEXITCODE -ne 0){throw 'Local inference activation failed'}
$agentDir=Join-Path $projectDir 'data\feynman-home\.feynman\agent'
New-Item -ItemType Directory -Force $agentDir | Out-Null
$modelFile=Join-Path $agentDir 'models.json'
if(-not(Test-Path -LiteralPath $modelFile)){
    @{
        providers=@{ollama=@{
            baseUrl='http://127.0.0.1:11434/v1';api='openai-completions';apiKey='ollama'
            models=@(@{id='evidencelab-local';name='Local EvidenceLab';reasoning=$true;contextWindow=16384;maxTokens=1600;input=@('text');thinkingLevelMap=@{off='none';minimal='none';low='none';medium='none';high='none'};samplingParams=@{temperature=0;reasoning_effort='none'};compat=@{supportsDeveloperRole=$false;supportsReasoningEffort=$true}})
        }}
    } | ConvertTo-Json -Depth 12 | Set-Content -LiteralPath $modelFile -Encoding utf8
}
& (Join-Path $PSScriptRoot 'feynman.ps1') model set ollama/evidencelab-local
if($LASTEXITCODE -ne 0){throw 'Feynman model configuration failed'}
Write-Output 'Local AI setup complete. Build the jar, then run tools/start-local.ps1.'
