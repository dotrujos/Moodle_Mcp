<#
.SYNOPSIS
  Smoke test do moodle-mcp.exe: handshake MCP + tools/list via stdio, sem Java no ambiente
  e sem chamar o Moodle (nenhuma tool é executada).

.EXAMPLE
  .\scripts\smoke-test.ps1
  .\scripts\smoke-test.ps1 -Exe C:\Ferramentas\moodle-mcp\moodle-mcp.exe
#>
param(
    [string]$Exe = (Join-Path $PSScriptRoot '..\build\dist\moodle-mcp\moodle-mcp.exe')
)

$ErrorActionPreference = 'Stop'
$Exe = (Resolve-Path $Exe).Path
$esperadas = @('baixar_arquivos', 'baixar_arquivos_curso', 'configurar_token', 'conteudo_curso', 'listar_cursos', 'notas', 'perfil', 'prazos')

$psi = [System.Diagnostics.ProcessStartInfo]::new($Exe)
$psi.UseShellExecute = $false
$psi.RedirectStandardInput = $true
$psi.RedirectStandardOutput = $true
$psi.RedirectStandardError = $true
$psi.StandardOutputEncoding = [System.Text.UTF8Encoding]::new($false)
# ambiente sem Java: prova que o .exe é autocontido
$psi.EnvironmentVariables.Remove('JAVA_HOME')
$psi.EnvironmentVariables.Remove('GRAALVM_HOME')
$psi.EnvironmentVariables['PATH'] = "$env:SystemRoot\System32;$env:SystemRoot"
$psi.EnvironmentVariables['MOODLE_SITE'] = 'http://127.0.0.1:9'   # nada é chamado; porta descartável

$p = [System.Diagnostics.Process]::Start($psi)
$p.StandardInput.AutoFlush = $true
$enviar = { param($json) $p.StandardInput.WriteLine($json) }
$ler = {
    param($id)
    $prazo = (Get-Date).AddSeconds(30)
    while ((Get-Date) -lt $prazo) {
        $linha = $p.StandardOutput.ReadLine()
        if ($null -eq $linha) { throw "stdout fechou antes da resposta $id" }
        try { $msg = $linha | ConvertFrom-Json } catch { throw "stdout com linha que não é JSON-RPC: $linha" }
        if ($msg.jsonrpc -ne '2.0') { throw "linha sem jsonrpc 2.0: $linha" }
        if ($msg.id -eq $id) { return $msg }
    }
    throw "timeout esperando resposta $id"
}

try {
    & $enviar '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"smoke","version":"1"}}}'
    $init = & $ler 1
    Write-Host "servidor: $($init.result.serverInfo.name) $($init.result.serverInfo.version)"
    & $enviar '{"jsonrpc":"2.0","method":"notifications/initialized"}'
    & $enviar '{"jsonrpc":"2.0","id":2,"method":"tools/list"}'
    $lista = & $ler 2
    $nomes = @($lista.result.tools | ForEach-Object { $_.name } | Sort-Object)
    Write-Host "tools: $($nomes -join ', ')"
    if (Compare-Object $esperadas $nomes) { throw "tools diferentes do esperado: $($nomes -join ', ')" }
    Write-Host 'OK' -ForegroundColor Green
}
finally {
    $p.StandardInput.Close()
    if (-not $p.WaitForExit(10000)) { $p.Kill() }
}
