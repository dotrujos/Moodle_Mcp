# Proposal

## Why

Hoje só dá para baixar **todos** os arquivos de um curso (`baixar_arquivos_curso`). Na prática você quer coisas como "o PDF de Circuitos Digitais do dia 12/03", "o PDF da última aula", "o PDF mais recente" ou "o arquivo chamado X". Quem entende esses pedidos é o próprio Claude: ele lê o conteúdo da disciplina e escolhe o que mais se parece com o pedido. Falta ao servidor (1) devolver o conteúdo com informação suficiente para essa escolha (datas, descrições, um identificador por arquivo) e (2) baixar só os arquivos escolhidos.

## What Changes

- `conteudo_curso` passa a devolver, além do que já devolve:
  - **por arquivo**: um `id` estável, datas de publicação e de modificação, tipo (MIME) e o caminho dentro de pastas do Moodle;
  - **por módulo**: o `id` e a descrição em texto curto;
  - **por seção**: o número e o resumo em texto curto.
  
  É com isso que o Claude decide o que é "a última aula" ou "o PDF do dia tal".
- Nova tool **`baixar_arquivos`**: recebe `cursoId`, a lista de `ids` escolhidos (vindos do `conteudo_curso`) e `destino` opcional. Ela baixa só esses arquivos, na mesma estrutura de pastas e com os mesmos nomes que o download completo produziria, para não duplicar arquivo se depois você baixar o curso inteiro.
- As descrições das tools orientam o fluxo: primeiro `conteudo_curso`, depois a escolha pelo Claude, depois `baixar_arquivos`. Se o pedido for ambíguo (vários candidatos parecidos), o Claude pergunta antes de baixar.
- A **disciplina é obrigatória** (`cursoId`). Não há busca em todas as disciplinas de uma vez. O Claude descobre o `cursoId` pelo nome da matéria via `listar_cursos` ou pergunta.
- `baixar_arquivos_curso` (curso inteiro) continua igual.
- Sem filtros no servidor (por data, nome, tipo): a interpretação do pedido fica com o Claude, como você definiu.

## Capabilities

### New Capabilities
_Nenhuma: as mudanças são no contrato das tools MCP existentes._

### Modified Capabilities
- `moodle-mcp-tools`: "Tool conteudo_curso" ganha id, datas, tipo, caminho e textos de seção e módulo. Entra um requisito novo, "Tool baixar_arquivos", para baixar arquivos selecionados. "Sem sobrescrita silenciosa" passa a valer igualmente para o download seletivo (os mesmos nomes do download completo).

## Impact

- **Código**: `MoodleTools` (`conteudo_curso`, nova `baixar_arquivos`, extração da lógica comum de caminhos e nomes do `baixar_arquivos_curso`), `Resultados` (novos campos e records) e os testes das tools e do `McpStdioIT` (`tools/list` passa a ter 8 tools).
- **API do Moodle**: nenhuma função nova. Continua usando `core_course_get_contents`, `core_course_get_courses_by_field` e o download por `/webservice/pluginfile.php`.
- **Compatibilidade**: `conteudo_curso` só ganha campos (os existentes não mudam). `baixar_arquivos_curso` não muda.
- **Tamanho da resposta**: cursos grandes devolvem JSON maior para o Claude ler. As descrições são cortadas para controlar isso.
- **Change em paralelo**: `encrypt-moodle-token` também altera a descrição da tool `baixar_arquivos_curso`. Quem for aplicada depois resolve o conflito trivial no texto.
