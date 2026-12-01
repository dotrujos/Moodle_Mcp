# Spec Delta

## MODIFIED Requirements

### Requirement: Servidor MCP stdio
Ao ser iniciado sem argumentos, o executável SHALL atender o protocolo MCP via stdin/stdout, escrevendo no stdout somente mensagens JSON-RPC (logs vão para stderr ou arquivo), e SHALL NOT abrir porta de rede.

#### Scenario: Handshake e listagem
- **WHEN** um cliente envia `initialize` e depois `tools/list`
- **THEN** o servidor responde com as tools `configurar_token`, `perfil`, `listar_cursos`, `prazos`, `notas`, `conteudo_curso`, `baixar_arquivos_curso` e `baixar_arquivos`, cada uma com descrição e esquema de parâmetros

#### Scenario: Sem porta aberta
- **WHEN** o servidor está em execução
- **THEN** nenhuma porta TCP fica em escuta pelo processo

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

## ADDED Requirements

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
