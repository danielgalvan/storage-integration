@echo off
setlocal EnableExtensions DisableDelayedExpansion
pushd "%~dp0" || exit /b 1
if exist ".local\node22\node_modules\node-win-x64\bin\node.exe" (
    set "PATH=%CD%\.local\node22\node_modules\node-win-x64\bin;%PATH%"
)
where.exe node.exe >nul 2>&1 || (
    echo Instale o Node.js 22.13 ou superior da serie 22.
    goto falha
)

if not defined JAVA_HOME (
    for /f "delims=" %%J in ('where.exe javac.exe 2^>nul') do if not defined JAVA_HOME (
        for %%H in ("%%~dpJ..") do set "JAVA_HOME=%%~fH"
    )
)
node.exe scripts\iniciar-dev.mjs
if errorlevel 1 goto falha
popd
exit /b 0

:falha
popd
echo Nao foi possivel iniciar o ambiente. Confira as mensagens acima.
pause
exit /b 1
