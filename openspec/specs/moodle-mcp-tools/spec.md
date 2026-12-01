# moodle-mcp-tools Specification

## Purpose

Servidor MCP via stdio que expõe ao Claude (ou outro cliente MCP) as consultas ao Moodle da Mackenzie — perfil, cursos, prazos, notas, conteúdo e download de arquivos — com resultados estruturados.

## Requirements

### Requirement: Servidor MCP stdio
Ao ser iniciado sem argumentos, o executável SHALL atender o protocolo MCP via stdin/stdout, escrevendo no stdout somente mensagens JSON-RPC (logs vão para stderr ou arquivo), e SHALL NOT abrir porta de rede.

#### Scenario: Handshake e listagem
- **WHEN** um cliente envia `initialize` e depois `tools/list`
- **THEN** o servidor responde com as tools `configurar_token`, `perfil`, `listar_cursos`, `prazos`, `notas`, `conteudo_curso`, `baixar_arquivos_curso` e `baixar_arquivos`, cada uma com descrição e esquema de parâmetros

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
A tool `conteudo_curso` SHALL receber `cursoId` e devolver as seções do curso (`numero`, `nome`, `resumo`), cada uma com seus módulos (`id`, `tipo`, `nome`, `descricao`) e, por módulo, os arquivos que têm URL, com `id`, `nome`, `caminho`, `tamanhoBytes`, `tipoMime`, `publicadoEm` e `modificadoEm`. Textos vindos de HTML SHALL ser devolvidos como texto simples, limitados a 300 caracteres.

#### Scenario: Curso com arquivos
- **WHEN** `conteudo_curso` é chamada
- **THEN** a estrutura seção → módulo → arquivo reflete `core_course_get_contents`, omitindo itens sem `fileurl`

#### Scenario: Metadados para escolha
- **WHEN** um arquivo do Moodle tem `timecreated`, `timemodified` e `mimetype`
- **THEN** o arquivo devolvido traz `publicadoEm` e `modificadoEm` em ISO-8601 no fuso local e `tipoMime` igual ao do Moodle

#### Scenario: Data ausente
- **WHEN** o Moodle não informa `timecreated` (ou informa 0) para um arquivo
- **THEN** `publicadoEm` é omitido (ou nulo), sem erro

#### Scenario: Descrição em HTML
- **WHEN** a seção tem resumo `<p>Aula de <b>12/03</b>: flip-flops</p>` 
- **THEN** `resumo` é `Aula de 12/03: flip-flops`

#### Scenario: Id estável
- **WHEN** `conteudo_curso` é chamada duas vezes sem mudanças no curso
- **THEN** cada arquivo tem o mesmo `id` nas duas respostas, e nenhum `id` se repete no curso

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
Dentro da mesma seção, arquivos de módulos diferentes com o mesmo nome SHALL receber um sufixo com o id do módulo; um arquivo local com o mesmo caminho e o mesmo tamanho informado pelo Moodle SHALL ser pulado. O nome final de cada arquivo SHALL ser o mesmo em `baixar_arquivos_curso` e em `baixar_arquivos`, independentemente de quais outros arquivos foram selecionados.

#### Scenario: Nome repetido entre módulos
- **WHEN** dois módulos da mesma seção têm `slides.pdf`
- **THEN** os dois são gravados, um deles como `slides (<idModulo>).pdf`

#### Scenario: Reexecução
- **WHEN** a tool roda de novo e os arquivos locais têm o mesmo tamanho
- **THEN** eles são contados como pulados e não são baixados de novo

#### Scenario: Seleção parcial com nome repetido
- **WHEN** só o segundo `slides.pdf` da seção é selecionado em `baixar_arquivos`
- **THEN** ele é gravado como `slides (<idModulo>).pdf`, o mesmo nome que teria no download completo

#### Scenario: Seletivo depois do completo
- **WHEN** o curso inteiro já foi baixado e depois um arquivo dele é pedido em `baixar_arquivos`
- **THEN** o arquivo é contado como pulado, sem criar uma segunda cópia

### Requirement: Tool baixar_arquivos
A tool `baixar_arquivos` SHALL receber `cursoId`, `ids` (lista não vazia de ids vindos de `conteudo_curso`) e `destino` opcional, e baixar somente esses arquivos para `<destino>\<nomeCurto sanitizado>\<seção sanitizada>\`, com a mesma pasta padrão de `baixar_arquivos_curso`. O resultado SHALL listar, por arquivo pedido, o caminho local e se foi baixado, pulado ou falhou.

#### Scenario: Baixar um PDF escolhido
- **WHEN** `baixar_arquivos` é chamada com o id de um único PDF
- **THEN** só esse arquivo é baixado, e o resultado traz o caminho completo dele

#### Scenario: Vários arquivos
- **WHEN** são passados três ids de seções diferentes
- **THEN** os três são baixados, cada um na pasta da sua seção

#### Scenario: Id desconhecido
- **WHEN** um dos ids não existe no curso (ou o curso mudou desde a listagem)
- **THEN** esse id aparece como falho com o motivo "não encontrado no curso", e os demais são baixados normalmente

#### Scenario: Lista vazia
- **WHEN** `ids` está ausente ou vazia
- **THEN** o resultado é erro de parâmetro, sem nenhum download

#### Scenario: Falha de um download
- **WHEN** o Moodle responde 404 para um dos arquivos
- **THEN** esse arquivo aparece como falho com o status HTTP, e os demais seguem

### Requirement: Orientação de uso nas descrições
As descrições de `conteudo_curso` e `baixar_arquivos` SHALL orientar o cliente a: listar o conteúdo da disciplina, escolher pelos metadados os arquivos que correspondem ao pedido do usuário (nome, datas, seção, descrição), perguntar ao usuário quando houver mais de um candidato plausível, e só então chamar `baixar_arquivos` com os ids escolhidos.

#### Scenario: Descrições no tools/list
- **WHEN** o cliente lista as tools
- **THEN** a descrição de `baixar_arquivos` diz que os ids vêm de `conteudo_curso`, e a de `conteudo_curso` cita os campos de data usados para pedidos como "a última aula"
