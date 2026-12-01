# Tasks

## 1. Metadados do conteúdo

- [x] 1.1 Implementar `textoSimples(html, max)` (D5); verificar com testes JUnit: tags e `<script>` removidos, `<br>`/`</p>` viram espaço, entidades nomeadas e numéricas decodificadas, espaços colapsados, corte em 300 com `…`, `null`/vazio viram `""`
- [x] 1.2 Implementar o id de arquivo `<idModulo>:<filepath><filename>` (D1) e estender os records `Secao`, `Modulo` e `Arquivo` (D4) e o `conteudo_curso`; verificar com `MoodleToolsTest` no stub: datas ISO a partir de `timecreated`/`timemodified`, `timecreated` 0 → `publicadoEm` nulo, `tipoMime`, `caminho` de arquivo em pasta, resumo HTML convertido, ids iguais em duas chamadas e únicos no curso, e o teste existente `conteudoOmiteSemUrl` ainda passando

## 2. Download seletivo

- [x] 2.1 Extrair o plano de download compartilhado `planejar(...)` (D2) e fazer o `baixar_arquivos_curso` usá-lo; verificar que o teste existente `baixarCursoCompleto` passa sem alteração
- [x] 2.2 Implementar a tool `baixar_arquivos` (D3) com `cursoId`, `ids` (`List<String>`, obrigatória e não vazia) e `destino` opcional, e o record `ResultadoSelecao`; verificar com `MoodleToolsTest` no stub: um id → só um GET de download no stub e caminho certo no resultado; três ids de seções diferentes; id desconhecido → `falhou` com "não encontrado no curso" e os outros baixados; ids duplicados contam uma vez; `ids` vazia → `ToolCallException` sem download; 404 → `falhou` com o status
- [x] 2.3 Verificar a paridade de nomes: selecionar só o segundo `slides.pdf` de uma seção gera `slides (<idModulo>).pdf`, e, depois de um `baixar_arquivos_curso`, o mesmo id em `baixar_arquivos` sai como `pulado` sem criar cópia (testes em `MoodleToolsTest`)

## 3. Descrições e protocolo

- [x] 3.1 Atualizar as descrições de `conteudo_curso`, `baixar_arquivos` e dos argumentos (D6); estender o `McpStdioIT` para esperar 8 tools, conferir que a descrição de `baixar_arquivos` cita `conteudo_curso`, que `ids` aparece como array no `inputSchema` e que um `tools/call` de `baixar_arquivos` com `ids` em JSON funciona contra o stub; verificar com `.\gradlew.bat smokeTest`
- [x] 3.2 Atualizar `scripts/smoke-test.ps1` (lista de tools esperadas) e o README (tabela de tools e uma seção "Baixar arquivos específicos" com exemplos de pedido: o PDF da última aula, o arquivo X, o PDF do dia tal); verificar rodando o script contra o `.exe` do `distZip`

## 4. Verificação integrada

- [x] 4.1 Rodar `.\gradlew.bat test`, `.\gradlew.bat distZip`, `.\scripts\smoke-test.ps1` e `.\gradlew.bat smokeTest "-PmcpExe=$PWD\build\dist\moodle-mcp\moodle-mcp.exe"`; verificar que tudo passa
- [x] 4.2 Pedir ao usuário um teste real pelo Claude (ex.: "baixe o PDF da última aula de <disciplina>") e conferir que só o arquivo esperado foi baixado; nenhum agente chama o Moodle real por conta própria

## Workflow follow-up

- Arquivar a change depois do teste do usuário (`npx openspec archive download-selected-files`).
