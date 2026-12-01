# Tasks

## 1. Limpeza do scaffold e dependências

- [x] 1.1 Remover `GreetingResource.java`, `MyRemoteService.java`, `GreetingResourceTest.java`, `GreetingResourceIT.java`, `src/main/docker/` e `.dockerignore`; verificar com listagem de `src/` que só restam `main/java`, `main/resources` e `test`
- [x] 1.2 Em `build.gradle.kts`, remover `quarkus-rest`, `quarkus-rest-client`, `quarkus-rest-client-jackson` e `rest-assured`; adicionar `quarkus-jackson`; manter `quarkus-arc`, `quarkus-mcp-server-stdio` e `quarkus-junit`; verificar que `.\gradlew.bat compileJava` passa usando um JDK 25 (GraalVM da tarefa 6.1 ou outro JDK 25 apontado em `JAVA_HOME`)
- [x] 1.3 Configurar `application.properties` (D9/D12): `moodle.site`, `moodle.download-dir`, `quarkus.banner.enabled=false`, `quarkus.log.console.stderr=true`, nível `WARN` (stdout/stderr UTF-8 forçados na `main`, ver D12); verificar que `.\gradlew.bat quarkusBuild` gera `build/quarkus-app/quarkus-run.jar`
- [x] 1.4 Acrescentar ao `.gitignore` `.moodle-token`, `.token`, `token` e `*.part`; verificar o conteúdo do arquivo

## 2. Token (`moodle-auth`)

- [x] 2.1 Implementar `TokenStore` (D8): decodificar URL `moodlemobile://` (padrão e urlsafe, padding, aspas), gravar em `%USERPROFILE%\.moodle-mcp\token`, resolver `MOODLE_TOKEN` → arquivo, mensagens de erro sem stack trace; verificar com testes JUnit cobrindo todos os cenários do spec `moodle-auth` (com `user.home` apontando para pasta temporária)
- [x] 2.2 Implementar `@QuarkusMain` (D2) com o subcomando `token`: grava e sai com 0, uso/erro sai com ≠ 0, sem iniciar o Quarkus; verificar rodando `java -jar build/quarkus-app/quarkus-run.jar token "<url de teste gerada no teste>"` e conferindo o código de saída e que o token não aparece na saída

## 3. Cliente da API (`moodle-api-client`)

- [x] 3.1 Criar stub do Moodle para testes com `com.sun.net.httpserver.HttpServer` (respostas fixas por `wsfunction`, contador de chamadas, status configurável, arquivos para download); verificar com um teste simples que o stub responde
- [x] 3.2 Implementar `MoodleClient.chamar(funcao, params)` (D3/D4/D5/D7): POST form-urlencoded, token do `TokenStore`, retry 2/4/8/16 s para 429/5xx/IO (com espera injetável para os testes), lock justo, `exception` → `MoodleException("Erro do Moodle [code]: message")`; verificar com testes no stub: sucesso, 503→200, 5×503, 404 sem retry, exceção do Moodle, chamadas paralelas serializadas
- [x] 3.3 Implementar `MoodleClient.baixar(fileurl, alvo)`: reescrita para `/webservice/pluginfile.php/` sem duplicar, `token` com `?` ou `&` conforme a URL, streaming para `.part` + move atômico, erro sem URL/token na mensagem; verificar com testes: as duas formas de URL, URL com query existente, conexão interrompida não deixa arquivo final, mensagem de erro sem `token=`

## 4. Tools MCP de consulta (`moodle-mcp-tools`)

- [x] 4.1 Criar o bean de tools com `configurar_token`, `perfil` e `listar_cursos`, records de saída com `@RegisterForReflection` e conversão de `MoodleException` em erro de tool (D6/D7); verificar com `@QuarkusTest` + stub que os campos do spec são devolvidos e que token ausente vira erro sem derrubar o servidor
- [x] 4.2 Implementar `prazos` (D11) com parâmetro `dias` (1–365, padrão 30), paginação por `aftereventid`, `diasRestantes`/`horasRestantes` com teto; verificar com testes: evento em 23 h → 1 dia / 23 h, 70 eventos em duas páginas → 70 itens, período vazio → lista vazia, `dias` fora da faixa → erro de parâmetro
- [x] 4.3 Implementar `notas` e `conteudo_curso`; verificar com testes no stub: item sem nome vira `Total do curso`, nota ausente vira `--`, `cursoId` ausente → erro, arquivos sem `fileurl` omitidos
- [x] 4.4 Confirmar que o encoder da extensão serializa os records/listas como JSON; se não, aplicar o fallback da D6; verificar inspecionando a resposta de `tools/call` num teste

## 5. Download de curso (`moodle-mcp-tools`)

- [x] 5.1 Implementar a sanitização de nomes e a montagem de caminhos (D10): caracteres inválidos, `..`, pontos/espaços finais, limite de 80 preservando extensão, prefixo `NN - ` na seção, sufixo ` (<idModulo>)` em colisão, verificação de contenção na pasta do curso; verificar com testes JUnit (`Aula 1: intro?.pdf` → `Aula 1_ intro_.pdf`, `..\..\x.exe` fica dentro, colisão gera sufixo estável)
- [x] 5.2 Implementar a tool `baixar_arquivos_curso` com `destino` opcional (`MOODLE_DOWNLOAD_DIR` → `%USERPROFILE%\Documents\Moodle`), pulo por tamanho e relatório (pasta, baixados, pulados, falhos com nomes); verificar com `@QuarkusTest` + stub numa pasta temporária: primeira execução baixa tudo, segunda pula tudo, arquivo com 404 entra em falhos e os demais seguem

## 6. Executável autocontido (`windows-distribution`)

- [x] 6.1 Preparar a máquina de build: JDK 25 com `jlink`/`jpackage` (GraalVM CE 25.0.5.1 extraído em `%USERPROFILE%\.jdks\graalvm-25-extract`); verificado com `java -version` = 25 e `jpackage` presente em `bin`
- [x] 6.2 Adicionar as tarefas Gradle `jlinkRuntime`, `appImage` e `distZip` (D12): runtime reduzido via `jlink` (módulos do `jdeps`), `jpackage --type app-image --win-console`, zip da pasta; rodar `.\gradlew.bat distZip` e verificar que `build/dist/moodle-mcp/moodle-mcp.exe` e o zip existem
- [x] 6.3 Criar `scripts/smoke-test.ps1` que envia `initialize`, `notifications/initialized` e `tools/list` ao `.exe` via stdin e confere as 7 tools e que o stdout é só JSON-RPC; verificar rodando o script contra `build/dist/moodle-mcp/moodle-mcp.exe` com `PATH` e `JAVA_HOME` sem Java (processo filho com ambiente limpo)
- [x] 6.4 Verificar o subcomando `token` no `.exe` com uma URL de teste (token falso) e `USERPROFILE` apontando para pasta temporária: código 0, arquivo criado, token não impresso
- [x] 6.5 Verificar acentos e protocolo completo no `.exe`: `.\gradlew.bat smokeTest -PmcpExe=<caminho do .exe>` (stub local, ambiente sem Java) passa
- [x] 6.6 Verificar que a pasta é relocável: extrair o zip numa pasta temporária fora do projeto e rodar o smoke test contra o `.exe` extraído

## 7. Documentação

- [x] 7.1 Escrever `README.md`: o que é, como obter o token (fluxo `launch.php` do README antigo, trocando `python moodle.py token` por `moodle-mcp.exe token`), tools disponíveis, variáveis `MOODLE_TOKEN`/`MOODLE_SITE`/`MOODLE_DOWNLOAD_DIR`, exemplos para `claude_desktop_config.json` e `claude mcp add`, pré-requisitos e comando de build, aviso de SmartScreen e de segurança do token; verificar que cada comando do README foi executado nas tarefas 6.x como está escrito

## 8. Verificação integrada

- [x] 8.1 Rodar `.\gradlew.bat test` e o smoke test do `.exe`; verificar que tudo passa
- [ ] 8.2 Pedir ao usuário um teste manual com a conta real (`perfil`, `listar_cursos`, `prazos`) pelo Claude Desktop ou Claude Code; nenhum agente chama o Moodle real por conta própria

## Workflow follow-up

- Arquivar a change depois do teste manual do usuário (`npx openspec archive moodle-mcp-server-native`).
