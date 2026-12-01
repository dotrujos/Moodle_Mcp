# moodle-mcp-tools Specification

## Purpose

Servidor MCP via stdio que expõe ao Claude (ou outro cliente MCP) as consultas ao Moodle da Mackenzie — perfil, cursos, prazos, notas, conteúdo e download de arquivos — com resultados estruturados.

## Requirements

### Requirement: Servidor MCP stdio
Ao ser iniciado sem argumentos, o executável SHALL atender o protocolo MCP via stdin/stdout, escrevendo no stdout somente mensagens JSON-RPC (logs vão para stderr ou arquivo), e SHALL NOT abrir porta de rede.

#### Scenario: Handshake e listagem
- **WHEN** um cliente envia `initialize` e depois `tools/list`
- **THEN** o servidor responde com as tools `configurar_token`, `perfil`, `listar_cursos`, `prazos`, `notas`, `conteudo_curso` e `baixar_arquivos_curso`, cada uma com descrição e esquema de parâmetros

#### Scenario: Sem porta aberta
- **WHEN** o servidor está em execução
- **THEN** nenhuma porta TCP fica em escuta pelo processo

### Requirement: Erros como resultado de tool
Falhas de uma tool (token ausente, erro do Moodle, parâmetro inválido, falha de rede) SHALL voltar como resultado de erro da tool com mensagem legível, sem derrubar o servidor e sem stack trace.

#### Scenario: Token ausente
- **WHEN** `listar_cursos` é chamada sem token configurado
- **THEN** o resultado é erro com a orientação de configuração e o servidor continua atendendo

### Requirement: Tool configurar_token
A tool `configurar_token` SHALL receber `url` (a URL `moodlemobile://token=...`), gravar o token conforme a capability `moodle-auth` e devolver só o caminho do arquivo.

#### Scenario: Configuração pelo chat
- **WHEN** a tool é chamada com URL válida
- **THEN** o resultado confirma a gravação e não contém o token

### Requirement: Tool perfil
A tool `perfil` SHALL devolver `nome`, `userid`, `site` e `versaoMoodle` do usuário dono do token.

#### Scenario: Token válido
- **WHEN** `perfil` é chamada
- **THEN** o resultado traz os quatro campos a partir de `core_webservice_get_site_info`

### Requirement: Tool listar_cursos
A tool `listar_cursos` SHALL devolver a lista de cursos em que o usuário está inscrito, cada um com `id`, `nome` e `nomeCurto`.

#### Scenario: Usuário com disciplinas
- **WHEN** `listar_cursos` é chamada
- **THEN** cada curso de `core_enrol_get_users_courses` aparece com os três campos

### Requirement: Tool prazos
A tool `prazos` SHALL devolver os eventos de ação do calendário de agora até `dias` dias à frente (padrão 30, entre 1 e 365), buscando todas as páginas, cada um com `quando` (ISO-8601 no fuso local), `diasRestantes`, `horasRestantes`, `curso` e `evento`.

#### Scenario: Prazo em menos de um dia
- **WHEN** um evento vence em 23 horas
- **THEN** `diasRestantes` é 1 (arredondado para cima) e `horasRestantes` é 23

#### Scenario: Mais de 50 eventos
- **WHEN** existem 70 eventos no período
- **THEN** os 70 são devolvidos

#### Scenario: Nada no período
- **WHEN** não há eventos
- **THEN** o resultado é uma lista vazia

### Requirement: Tool notas
A tool `notas` SHALL receber `cursoId` (inteiro obrigatório) e devolver os itens de nota do usuário, cada um com `item` (ou `Total do curso` quando sem nome) e `nota` (valor formatado ou `--`).

#### Scenario: Curso com notas
- **WHEN** `notas` é chamada com um `cursoId` válido
- **THEN** os itens de `gradereport_user_get_grade_items` do próprio usuário são devolvidos

#### Scenario: cursoId ausente
- **WHEN** `notas` é chamada sem `cursoId`
- **THEN** o resultado é erro de parâmetro

### Requirement: Tool conteudo_curso
A tool `conteudo_curso` SHALL receber `cursoId` e devolver as seções do curso, cada uma com seus módulos (`tipo`, `nome`) e, por módulo, os arquivos (`nome`, `tamanhoBytes`) que têm URL.

#### Scenario: Curso com arquivos
- **WHEN** `conteudo_curso` é chamada
- **THEN** a estrutura seção → módulo → arquivo reflete `core_course_get_contents`, omitindo itens sem `fileurl`

### Requirement: Tool baixar_arquivos_curso
A tool `baixar_arquivos_curso` SHALL receber `cursoId` e `destino` opcional, e baixar todos os arquivos do curso para `<destino>\<nomeCurto sanitizado>\<seção sanitizada>\`. Sem `destino`, usa `MOODLE_DOWNLOAD_DIR` ou `%USERPROFILE%\Documents\Moodle`.

#### Scenario: Download completo
- **WHEN** a tool é chamada para um curso com arquivos
- **THEN** o resultado informa a pasta final e as contagens de baixados, pulados e falhos, com a lista dos que falharam

### Requirement: Nomes de arquivo seguros
Nomes de pasta e de arquivo vindos do Moodle SHALL ser sanitizados: caracteres inválidos no Windows (`<>:"/\|?*` e controle) viram `_`, `..` e espaços/pontos finais são removidos, e o comprimento é limitado; o caminho final SHALL ficar dentro da pasta de destino.

#### Scenario: Nome com caracteres inválidos
- **WHEN** o arquivo se chama `Aula 1: intro?.pdf`
- **THEN** ele é gravado como `Aula 1_ intro_.pdf`

#### Scenario: Tentativa de path traversal
- **WHEN** o nome do arquivo é `..\..\x.exe`
- **THEN** o arquivo é gravado dentro da pasta do curso, nunca fora

### Requirement: Sem sobrescrita silenciosa
Dentro da mesma seção, arquivos de módulos diferentes com o mesmo nome SHALL receber um sufixo com o id do módulo; um arquivo local com o mesmo caminho e o mesmo tamanho informado pelo Moodle SHALL ser pulado.

#### Scenario: Nome repetido entre módulos
- **WHEN** dois módulos da mesma seção têm `slides.pdf`
- **THEN** os dois são gravados, um deles como `slides (<idModulo>).pdf`

#### Scenario: Reexecução
- **WHEN** a tool roda de novo e os arquivos locais têm o mesmo tamanho
- **THEN** eles são contados como pulados e não são baixados de novo
