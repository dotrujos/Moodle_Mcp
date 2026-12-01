# Design

## Context

- `MoodleTools.conteudoCurso` hoje devolve `Secao(nome, modulos)`, `Modulo(tipo, nome, arquivos)` e `Arquivo(nome, tamanhoBytes)`, sem datas nem ids.
- `MoodleTools.baixarArquivosCurso` percorre `core_course_get_contents` na ordem do Moodle. Para cada seção (pasta `NN - <nome>`), um `NomesArquivo.Secao` reserva os nomes, com sufixo ` (<idModulo>)` em colisão. Depois aplica o pulo por tamanho, valida a contenção e chama `MoodleClient.baixar`. Arquivos de módulos do tipo pasta (`folder`) usam só o `filename`, achatados na pasta da seção.
- O `core_course_get_contents` já traz, por item de `contents`: `filename`, `filepath`, `filesize`, `fileurl`, `timecreated`, `timemodified`, `mimetype`. Por módulo: `id`, `modname`, `name`, `description` (HTML, opcional). Por seção: `section` (número), `name`, `summary` (HTML).
- A interpretação de pedidos como "última aula" ou "PDF do dia 12/03" fica com o Claude (decisão do usuário): o servidor só expõe metadados e baixa por id.
- A change `encrypt-moodle-token`, ainda não aplicada, mexe na descrição de `baixar_arquivos_curso` e no `TokenStore`. O único ponto em comum é o texto da descrição, que se resolve na aplicação da segunda change.
- Requisitos: `specs/moodle-mcp-tools/spec.md` (delta).

## Goals / Non-Goals

**Goals:**
- Dar ao Claude metadados suficientes para escolher arquivos em linguagem natural.
- Download seletivo com os **mesmos caminhos** do download completo.
- Nenhuma chamada nova à API do Moodle e nenhuma mudança no comportamento existente.

**Non-Goals:**
- Filtros no servidor (data, nome, tipo, "mais recente") e busca em todas as disciplinas sem `cursoId`.
- Novas pastas por subpasta do módulo `folder` (o achatamento atual continua).
- Notificações de progresso MCP.

## Decisions

### D1. Id de arquivo: `<idModulo>:<filepath><filename>`
Exemplo: `4512:/aula03.pdf` ou `4513:/listas/lista1.pdf`.
- Por quê: o `idModulo` é único no site, e `filepath + filename` é único dentro do módulo. O id é estável entre chamadas, legível nos logs do Claude, e é reconstruído a partir do mesmo `core_course_get_contents`, sem estado no servidor.
- *Alternativa*: índice sequencial. Rejeitada: muda se o professor adicionar arquivo entre a listagem e o download.
- *Alternativa*: hash da `fileurl`. Rejeitada: opaco e sem vantagem.

### D2. Um "plano de download" compartilhado
Extrair do `baixarArquivosCurso` uma função pura `planejar(JsonNode secoes, Path pastaCurso) → List<ItemPlano(id, nomeOriginal, alvo, fileurl, filesize)>`, que percorre **todos** os arquivos na ordem do Moodle, com a mesma reserva de nomes por seção.
- `baixar_arquivos_curso` executa o plano inteiro (comportamento idêntico ao atual).
- `baixar_arquivos` executa só os itens cujos `id` foram pedidos.
- Como a reserva de nomes vê sempre o curso inteiro, o segundo `slides.pdf` se chama `slides (<idModulo>).pdf` tanto no download completo quanto no seletivo. Isso atende ao requisito de nomes iguais e evita cópia duplicada.

### D3. Execução por item com resultado individual
Um record novo `ResultadoSelecao(String pasta, List<ItemBaixado> itens)`, com `ItemBaixado(id, nome, caminho, status, motivo)` e `status` ∈ `baixado | pulado | falhou`. Pedidos com ids duplicados contam uma vez. Ids ausentes no plano viram `falhou` com o motivo "não encontrado no curso". O caminho no resultado permite ao Claude dizer onde o arquivo ficou.
- O `baixar_arquivos_curso` mantém o seu `RelatorioDownload` atual (compatibilidade).

### D4. Metadados no `conteudo_curso`
Novos campos, sem remover nenhum dos atuais:
- `Secao(numero, nome, resumo, modulos)`;
- `Modulo(id, tipo, nome, descricao, arquivos)`;
- `Arquivo(id, nome, caminho, tamanhoBytes, tipoMime, publicadoEm, modificadoEm)`.

As datas saem em ISO-8601 com `ZoneId.systemDefault()` (o mesmo formato do `prazos`). Valores 0 ou ausentes viram `null`.

### D5. HTML → texto simples
Uma função `textoSimples(String html, int max)`: remove `<script>`/`<style>` e as tags, converte `<br>`/`</p>` em espaço, decodifica as entidades comuns (`&nbsp; &amp; &lt; &gt; &quot; &#39;` e as numéricas `&#NNN;`/`&#xHH;`), colapsa espaços e corta em 300 caracteres com `…`. Sem dependência nova.
- *Alternativa*: jsoup. Rejeitada: dependência extra no runtime para um uso pequeno.

### D6. Descrições das tools guiam o fluxo
- `conteudo_curso`: "Lista seções, módulos e arquivos de uma disciplina com id, datas de publicação/modificação, tipo e descrições. Use para achar arquivos pedidos em linguagem natural (ex.: a aula mais recente = maior `publicadoEm`)."
- `baixar_arquivos`: "Baixa só os arquivos escolhidos. Os `ids` vêm de `conteudo_curso`. Se houver mais de um candidato plausível para o pedido, pergunte ao usuário antes. Sem `destino`, usa a pasta padrão."
- `@ToolArg ids`: `List<String>`, obrigatório. A extensão MCP gera o schema `array` de `string`.

## Risks / Trade-offs

- [Resposta grande em cursos com muitos arquivos] → descrições limitadas a 300 caracteres e módulos sem arquivo continuam com lista vazia. Se ficar pesado, uma evolução futura pode adicionar um parâmetro para omitir módulos sem arquivo.
- [Claude escolhe o arquivo errado] → a descrição pede confirmação quando houver ambiguidade, e o resultado mostra exatamente o que foi baixado e onde.
- [Data de publicação ≠ data da aula] → por isso também vão os nomes e resumos da seção, para o Claude cruzar. É decisão do usuário deixar essa interpretação com o Claude.
- [Curso muda entre a listagem e o download] → ids que sumiram aparecem como falhos com motivo claro. Os outros seguem.
- [Refatorar o `baixar_arquivos_curso`] → os testes atuais dele (`baixarCursoCompleto`) precisam continuar passando sem alteração.

## Migration Plan

Nada a migrar: os campos são aditivos e a tool é nova. Basta gerar uma nova versão do zip e reiniciar o Claude.
