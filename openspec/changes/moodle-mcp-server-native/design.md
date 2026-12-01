# Design

## Context

- **Versão do Quarkus (decidido na implementação):** o scaffold veio com Quarkus 4.0.1, mas o `quarkus-mcp-server` 2.1.0 (última versão publicada, e a que o próprio BOM 4.0.1 escolhe) ainda usa `io.quarkus.jackson.ObjectMapperCustomizer`, removido no Quarkus 4 (Jackson 3). O build falha com `NoClassDefFoundError`. O projeto usa **Quarkus 3.40.1** (última 3.x) até sair um `quarkus-mcp-server` compatível com o 4.x.
- `C:\Pessoal\mcp.moodle` era um scaffold Quarkus (Gradle 9.9, Kotlin DSL, Java 25) com `quarkus-mcp-server-stdio` já declarado, mais restos do gerador: `quarkus-rest` (sobe servidor HTTP na 8080), `quarkus-rest-client*`, `GreetingResource`, `MyRemoteService`, testes com RestAssured e Dockerfiles. Nada disso é aproveitável além do build e da extensão MCP.
- O comportamento de referência é o `C:\Pessoal\moodle\moodle.py` (172 linhas): um `chamar()` central com POST + retry, seis comandos de leitura e `salvar_token`. Os bugs a corrigir estão listados em `clear_engineering.md` (seção 5) e viraram requisitos nos specs.
- Máquina atual: `java` no PATH é Temurin 8; há JDK 21 em `~/.jdks`; **não há GraalVM/`native-image` nem Docker**. Windows 11, PowerShell, console cp1252.
- A pasta não é repositório git.
- **Empacotamento (decidido na implementação):** o GraalVM `native-image` no Windows exige o Visual Studio Build Tools (MSVC), que o usuário optou por não instalar. A entrega passou a ser `jlink` + `jpackage` (ver D12).
- Requisitos: ver `specs/` (`moodle-auth`, `moodle-api-client`, `moodle-mcp-tools`, `windows-distribution`).

## Goals / Non-Goals

**Goals:**
- Um `moodle-mcp.exe` (com runtime embutido) que é, ao mesmo tempo, o servidor MCP stdio e o utilitário `token`.
- Build só com JDK 25, sem compilador C/C++.
- Código pequeno e sem reflexão "mágica", para que um build nativo (GraalVM) continue possível no futuro sem configuração manual.
- Testes automatizados que nunca tocam o Moodle real.

**Non-Goals:**
- Transporte MCP HTTP/SSE.
- Cache de respostas ou persistência além do token.
- Assinatura de código do `.exe` ou instalador (MSI).

## Decisions

### D1. Manter Quarkus + `quarkus-mcp-server-stdio`
Tools declaradas com `@Tool`/`@ToolArg` em um bean CDI. O scaffold já está em Quarkus, e ele mantém aberta a porta para um build nativo (GraalVM) no futuro.
- *Alternativa*: Java puro + MCP Java SDK oficial. Rejeitada: o scaffold já está em Quarkus e a extensão cuida do protocolo.

### D2. `@QuarkusMain` próprio para o subcomando `token`
Uma classe `main` verifica `args[0] == "token"`: nesse caso extrai e grava o token **sem iniciar o Quarkus** e chama `System.exit`. Qualquer outro caso chama `Quarkus.run(args)` e o servidor MCP stdio assume. Assim o stdout do modo MCP nunca recebe texto que não seja JSON-RPC.
- *Alternativa*: só tool `configurar_token`. Rejeitada como única via porque o primeiro uso acontece antes de o cliente MCP estar configurado; a tool fica como conveniência.

### D3. `java.net.http.HttpClient` em vez do REST client do Quarkus
Um `MoodleClient` (`@ApplicationScoped`) com `HttpClient` HTTP/1.1, timeout de conexão 30 s, timeout de requisição 60 s (download 300 s). Corpo form-urlencoded montado à mão. Downloads com `BodyHandlers.ofFile` para `<alvo>.part` e `Files.move(..., REPLACE_EXISTING, ATOMIC_MOVE)` ao final.
- Motivo: retry, streaming para arquivo e o `token` na query ficam sob controle direto, sem interfaces anotadas nem provedores JAX-RS.
- *Alternativa*: `quarkus-rest-client` com interface `@RegisterRestClient`. Rejeitada: form dinâmico com `wsfunction` arbitrária, streaming e retry customizado ficariam mais complexos.
- HTTPS usa o `cacerts` do runtime embutido (módulo `java.base`), sem configuração extra.

### D4. Retry manual só nas leituras
Laço de até 5 tentativas (1 + 4 retries), espera 2, 4, 8, 16 s (respeitando `Retry-After` se vier e for ≤ 60 s) para `IOException`/`HttpTimeoutException` ou status 429/500/502/503/504. O método recebe um flag `idempotente`; hoje todas as chamadas passam `true`. Isso deixa explícito o aviso do `clear_engineering.md` sobre não repetir escritas.
- *Alternativa*: SmallRye Fault Tolerance (`@Retry`). Rejeitada: não distingue status HTTP sem código extra e adiciona outra extensão ao nativo.

### D5. Serialização das chamadas
Um `ReentrantLock` justo em volta de cada requisição (API e download). O cliente MCP pode disparar tools em paralelo; o servidor da Mackenzie bloqueia rajadas.

### D6. JSON: `JsonNode` para entrada, `record`s para saída
Respostas do Moodle lidas como `JsonNode` (Jackson, via `quarkus-jackson`), sem classes de mapeamento. Resultados das tools são `record`s com `@RegisterForReflection`, serializados em JSON pelo encoder padrão da extensão MCP. Se o encoder padrão não serializar `record`/lista como esperado, a tool devolve `String` com o JSON produzido pelo `ObjectMapper` injetado.

### D7. Erros
Uma exceção de domínio `MoodleException(String mensagem)` para token ausente, erro do Moodle (`Erro do Moodle [code]: message`), HTTP e parâmetros. As tools a convertem em `ToolResponse.error(...)` (ou lançam `ToolCallException`, que a extensão converte). URLs nunca entram na mensagem; downloads informam nome do arquivo + status.

### D8. Token
- `TokenStore`: `MOODLE_TOKEN` (env) → arquivo `%USERPROFILE%\.moodle-mcp\token` (`System.getProperty("user.home")`). Lido a cada chamada, para que `configurar_token` valha sem reiniciar o servidor.
- Decodificação: remove aspas/espaços, troca `-`/`_` por `+`/`/`, completa padding, `Base64.getDecoder()`; `IllegalArgumentException` vira mensagem de formato inválido.
- Usada tanto pela `main` (D2) quanto pela tool, então fica em classe estática sem CDI.
- Permissões: no Windows o perfil do usuário já é restrito ao dono; não há ACL extra.

### D9. Configuração
`moodle.site` (padrão `https://graduacao.mackenzie.br`) e `moodle.download-dir` em `application.properties`; o Quarkus mapeia `MOODLE_SITE` e `MOODLE_DOWNLOAD_DIR` automaticamente. Os testes apontam `moodle.site` para um stub local.

### D10. `baixar_arquivos_curso`
1. `core_course_get_courses_by_field(field=id, value=cursoId)` → `shortname`.
2. Pasta: `<destino>\<sanitizar(shortname)>\<NN - sanitizar(nome da seção)>` (NN = posição da seção, para manter a ordem).
3. Para cada módulo/arquivo com `fileurl`: nome sanitizado; se já usado nesta seção nesta execução, sufixo ` (<idModulo>)` antes da extensão. A ordem do Moodle é estável, então reexecuções geram os mesmos nomes.
4. Pula se o arquivo existe e o tamanho == `filesize`; senão baixa (D3).
5. Valida `alvo.normalize().startsWith(pastaCurso)` antes de gravar.
`sanitizar`: troca `<>:"/\|?*` e `\p{Cntrl}` por `_`, remove `..`, apara espaços/pontos finais, limita a 80 caracteres preservando a extensão; nome vazio vira `_`.
- *Alternativa*: prefixo com id do módulo em todos os arquivos. Rejeitada: piora a leitura dos nomes no caso comum, sem colisão.

### D11. `prazos`
`agora = Instant.now()` uma vez. Página com `limitnum=50`; enquanto vier página cheia, repete com `aftereventid=<id do último>`. `horasRestantes = ceil(segundos/3600)`, `diasRestantes = ceil(segundos/86400)`. `quando` em ISO-8601 com `ZoneId.systemDefault()`.

### D12. Empacotamento com `jlink` + `jpackage`
- Pré-requisito da máquina de build: só um **JDK 25** com `jlink`/`jpackage` (usado: GraalVM CE 25.0.5.1, mas qualquer JDK 25 serve). Nada de MSVC.
- Entrada: o layout *fast-jar* do Quarkus (`build/quarkus-app/`, com `quarkus-run.jar` + `lib/` + `app/` + `quarkus/`), copiado inteiro pelo `jpackage --input`.
- Runtime: `jlink` com os módulos que o `jdeps --print-module-deps` indicar sobre o fast-jar, mais `jdk.crypto.cryptoapi`/`jdk.localedata` se necessário, com `--strip-debug --no-header-files --no-man-pages`, para reduzir o tamanho.
- Launcher: `jpackage --type app-image --win-console --name moodle-mcp --main-jar quarkus-run.jar --runtime-image <jlink>`. O `--win-console` é obrigatório: sem ele o `.exe` é de subsistema GUI e o stdio não funciona de forma confiável.
- Saída: `build/dist/moodle-mcp/` (`moodle-mcp.exe`, `app/`, `runtime/`) e `build/dist/moodle-mcp-<versão>-windows-x64.zip`. Tarefas Gradle `jlinkRuntime` → `appImage` → `distZip`.
- *Alternativa*: GraalVM `native-image`, que gera um arquivo único e inicia mais rápido. Rejeitada por ora porque exige o Visual Studio Build Tools. O código continua compatível com ela (sem reflexão manual), caso o MSVC seja instalado depois.
- *Alternativa*: uber-jar + Launch4j/warp. Rejeitadas: ferramentas de terceiros, sem ganho sobre o `jpackage` do próprio JDK.
- Acentos no JSON-RPC: com stdout redirecionado, o Java no Windows usa cp1252 (confirmado no smoke test). Por isso a `main` substitui `System.out`/`System.err` por `PrintStream` UTF-8 sobre `FileDescriptor.out/err` antes de `Quarkus.run`.
- Logs: `quarkus.banner.enabled=false`, `quarkus.log.console.stderr=true`, nível `WARN` por padrão.

### D13. Testes
- JUnit puro: `TokenStore` (decodificação), sanitização/caminhos, reescrita de URL, cálculo de dias/horas, montagem de nomes com colisão.
- `@QuarkusTest` com stub do Moodle em `com.sun.net.httpserver.HttpServer` (JDK, sem dependência nova) servindo respostas fixas, retries (503 → 200), exceção do Moodle e arquivos para download. `moodle.site` aponta para o stub; `user.home`/`MOODLE_TOKEN` controlados no teste.
- Smoke do `.exe`: script PowerShell que envia `initialize` + `notifications/initialized` + `tools/list` pelo stdin e confere as 7 tools. Não chama tools que acessam a rede.
- Protocolo ponta a ponta: `McpStdioIT` (tarefa Gradle `smokeTest`, fora do `test`) sobe o processo real — jar JVM por padrão, ou o `.exe` com `-PmcpExe=<caminho>` e ambiente sem Java — apontado para o stub, e confere `initialize`, `tools/list`, `tools/call` com acentos, erro de tool e que todo o stdout é JSON-RPC.
- Chamada real ao Moodle: só manual, pelo usuário.

## Risks / Trade-offs

- [Entrega é uma pasta de ~50 MB, não um arquivo único] → aceito pelo usuário em troca de não instalar o MSVC; distribuída como zip, e o README diz para copiar a pasta inteira.
- [Início mais lento que o nativo (JVM + Quarkus, ~1–2 s)] → aceitável para um servidor MCP que fica aberto durante a sessão.
- [Faltar algum módulo no `jlink`] → `McpStdioIT` e o smoke test rodam contra o `.exe` empacotado, com ambiente sem Java.
- [Incompatibilidade de versões] → ocorreu entre Quarkus 4.0.1 e `quarkus-mcp-server` 2.1.0; resolvido com Quarkus 3.40.1 (ver Context). Build JVM e testes passam com GraalVM CE 25.0.5.1.
- [Encoding do stdout no Windows quebra acentos] → ocorreu no smoke test; resolvido na `main` (D12) e coberto por `McpStdioIT`.
- [O encoder da extensão MCP não serializar `record`] → fallback da D6 (devolver JSON como `String`).
- [Antivírus/SmartScreen bloquear `.exe` não assinado] → documentar no README ("Mais informações → Executar assim mesmo"); assinatura fica fora de escopo.
- [Token na query string do download pode aparecer em logs de proxy] → limitação do próprio Moodle; documentada, nunca logada por nós.
- [Execução serializada torna downloads grandes lentos] → aceito; é exatamente o que evita o bloqueio do servidor.
- [Tool `baixar_arquivos_curso` longa estourar timeout do cliente MCP] → o resultado só sai no fim; documentar e, se necessário, enviar notificações de progresso MCP numa iteração futura.

## Migration Plan

1. O Python em `C:\Pessoal\moodle` continua funcionando e não é alterado; os dois usam tokens em locais diferentes.
2. Usuário roda `moodle-mcp.exe token "<url>"` uma vez (ou define `MOODLE_TOKEN`).
3. Extrai o zip numa pasta fixa e registra o `moodle-mcp.exe` dela no Claude Desktop/Claude Code.
4. Rollback: remover a entrada do cliente MCP e apagar a pasta; nada mais é alterado no sistema.
