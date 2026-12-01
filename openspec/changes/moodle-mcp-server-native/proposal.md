# Proposal

## Why

O cliente atual (`C:\Pessoal\moodle\moodle.py`) só roda com Python + `requests` instalados e só é usado pelo terminal. Portar para Java como **servidor MCP stdio**, distribuído como um `moodle-mcp.exe` autocontido (runtime Java embutido via `jpackage`) que não exige Java instalado, permite que o Claude (ou qualquer cliente MCP) consulte o Moodle da Mackenzie diretamente — e aproveita o port para corrigir os bugs já levantados no `clear_engineering.md` (download que sobrescreve arquivos, nomes sem sanitização, token ausente com erro cru etc.).

## What Changes

- Substituir o scaffold Quarkus atual (`GreetingResource`, `MyRemoteService`, testes REST, Dockerfiles) por um servidor MCP stdio real, usando a extensão `quarkus-mcp-server-stdio` já declarada.
- Expor como **tools MCP** as mesmas operações do `moodle.py`: perfil (`eu`), cursos, prazos, notas, conteúdo e baixar arquivos de um curso.
- Configuração do token sem Python:
  - tool MCP `configurar_token` que recebe a URL `moodlemobile://token=...`;
  - invocação de linha de comando única `moodle-mcp.exe token "<url>"` (fora do modo MCP) para o primeiro uso;
  - variável de ambiente `MOODLE_TOKEN` como alternativa, com precedência sobre o arquivo.
- Token guardado fora da pasta do projeto (`%USERPROFILE%\.moodle-mcp\token`), nunca devolvido em respostas de tool nem em logs.
- Cliente HTTP com retry e backoff apenas para chamadas de leitura (o servidor da Mackenzie derruba rajadas), erros do Moodle convertidos em erro de tool legível.
- `baixar` corrigido: destino configurável, subpastas por seção, nomes sanitizados, download em streaming, pulo por tamanho igual, sem sobrescrita silenciosa entre módulos.
- `prazos` corrigido: "agora" calculado uma vez e dias/horas restantes arredondados corretamente; paginação além de 50 eventos.
- Empacotamento com `jlink` + `jpackage` gerando a pasta `moodle-mcp\` (`moodle-mcp.exe` de console + runtime Java reduzido) e um zip dela para Windows x64, sem servidor HTTP embutido (remove `quarkus-rest`). Não exige compilador C/C++ (o GraalVM `native-image` exigiria o Visual Studio Build Tools, que não será instalado).
- README novo com: obtenção do token, configuração no Claude Desktop/Claude Code, build da pasta/zip.

Fora de escopo: CLI interativa com os subcomandos do `moodle.py`; funções de escrita da API (envio de tarefa, mensagens); Canvas (`canvas.py`); alterar a pasta `C:\Pessoal\moodle` (o Python continua lá, intocado); builds para Linux/macOS.

## Capabilities

### New Capabilities
- `moodle-auth`: obtenção, armazenamento e resolução do token do app móvel do Moodle (URL `moodlemobile://`, arquivo local, variável de ambiente) e proteção do segredo.
- `moodle-api-client`: acesso à API REST de Web Services do Moodle — requisição, retry/backoff para leituras, tratamento de exceções do Moodle e download de arquivos via `/webservice/pluginfile.php`.
- `moodle-mcp-tools`: o servidor MCP stdio e o contrato de cada tool exposta (perfil, cursos, prazos, notas, conteúdo, baixar, configurar token).
- `windows-distribution`: empacotamento como pasta autocontida (`moodle-mcp.exe` + runtime embutido) para Windows que roda sem JRE instalado, e como ele é registrado em clientes MCP.

### Modified Capabilities
_Nenhuma — `openspec/specs/` está vazio._

## Impact

- **Código**: `src/main/java/com/gabrielaraujo/mcp/moodle/` reescrito; arquivos do scaffold removidos (`GreetingResource`, `MyRemoteService`, `GreetingResourceTest`, `GreetingResourceIT`, `src/main/docker/`, `.dockerignore`).
- **Build**: `build.gradle.kts` perde `quarkus-rest`/`quarkus-rest-client*`/`rest-assured`; ganha `quarkus-jackson`. `application.properties` passa a configurar MCP stdio, site do Moodle, logs fora do stdout.
- **Ferramentas de build** (só na máquina que compila): um JDK 25 com `jlink` e `jpackage` (usado: GraalVM CE 25 em `%USERPROFILE%\.jdks`). Sem Visual Studio Build Tools. **Trade-off**: a entrega é uma pasta (~50 MB, zipada), não um arquivo único.
- **Sistemas externos**: `graduacao.mackenzie.br` (somente leitura). Nenhum teste automatizado chama o servidor real.
- **Segurança**: novo local do token em `%USERPROFILE%\.moodle-mcp\`; `.gitignore` reforçado.
