$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath (Join-Path $PSScriptRoot '..')
try { $Host.UI.RawUI.WindowTitle = 'Tasy Storage - Desenvolvimento Local' } catch { }

$localNode = Join-Path $PWD '.local\node22\node_modules\node-win-x64\bin'
if (Test-Path (Join-Path $localNode 'node.exe')) {
    $env:Path = "$localNode;$env:Path"
}

if (-not (Get-Command node.exe -ErrorAction SilentlyContinue)) {
    Write-Host 'Instale o Node.js 22.13 ou superior da serie 22.' -ForegroundColor Red
    return
}

if (-not $env:JAVA_HOME) {
    $javac = Get-Command javac.exe -ErrorAction SilentlyContinue
    if ($javac) {
        $env:JAVA_HOME = Split-Path (Split-Path $javac.Source -Parent) -Parent
    }
}

if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\javac.exe'))) {
    Write-Host 'Instale o JDK 21 e configure JAVA_HOME.' -ForegroundColor Red
    return
}

& node.exe scripts\iniciar-dev.mjs
if ($LASTEXITCODE -ne 0) {
    Write-Host 'A inicializacao falhou. Leia a mensagem acima.' -ForegroundColor Red
}
