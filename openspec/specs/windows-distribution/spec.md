# windows-distribution Specification

## Purpose

Distribuir o servidor MCP do Moodle para Windows x64 como uma pasta autocontida (com um zip correspondente) cujo `moodle-mcp.exe` funciona numa máquina sem Java instalado, pronta para ser registrada em clientes MCP.

## Requirements

### Requirement: Executável autocontido sem JRE instalado
O build SHALL produzir a pasta `moodle-mcp\`, com `moodle-mcp.exe` e o runtime Java embutido, e um zip dela. Copiando a pasta inteira, o `.exe` SHALL rodar numa máquina Windows x64 sem Java, sem `JAVA_HOME` e sem Java no `PATH`.

#### Scenario: Máquina sem Java
- **WHEN** a pasta extraída do zip é colocada em qualquer lugar de uma máquina Windows sem Java no PATH e `moodle-mcp.exe` é iniciado por um cliente MCP
- **THEN** ele responde a `initialize` e `tools/list` via stdio

#### Scenario: Comando token na máquina sem Java
- **WHEN** `moodle-mcp.exe token "<url válida>"` é executado nessa máquina
- **THEN** o token é gravado e o processo termina com código 0

### Requirement: Executável de console
O `moodle-mcp.exe` SHALL ser um programa de console, com stdin, stdout e stderr utilizáveis quando iniciado por um cliente MCP ou por um terminal.

#### Scenario: Iniciado por cliente MCP
- **WHEN** um cliente inicia o `.exe` com stdin/stdout redirecionados
- **THEN** as mensagens JSON-RPC trafegam por esses canais, em UTF-8

### Requirement: HTTPS funcional no runtime embutido
O runtime embutido SHALL conseguir abrir conexões HTTPS com o certificado público de `graduacao.mackenzie.br`, sem configuração extra do usuário.

#### Scenario: Chamada real
- **WHEN** o usuário configura um token válido e chama a tool `perfil` pelo `.exe`
- **THEN** a resposta do Moodle é obtida sem erro de TLS

### Requirement: Build reproduzível documentado
O projeto SHALL ter um comando de build documentado no README que gera a pasta e o zip a partir do código, usando só um JDK 25 (sem compilador C/C++).

#### Scenario: Build documentado
- **WHEN** um desenvolvedor com um JDK 25 roda o comando do README
- **THEN** a pasta `moodle-mcp\` com `moodle-mcp.exe` e o zip aparecem no diretório de saída indicado

### Requirement: Registro em cliente MCP
O README SHALL trazer exemplos de configuração para Claude Desktop e Claude Code apontando para o `.exe` dentro da pasta, incluindo o uso opcional de `MOODLE_TOKEN`, `MOODLE_SITE` e `MOODLE_DOWNLOAD_DIR`.

#### Scenario: Claude Desktop
- **WHEN** o usuário adiciona o trecho de exemplo em `claude_desktop_config.json` com o caminho do `.exe`
- **THEN** as tools do Moodle aparecem no Claude Desktop após reiniciar
