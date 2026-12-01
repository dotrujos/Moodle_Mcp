# moodle-auth Specification

## Purpose

Obter, guardar e resolver o token do app móvel do Moodle da Mackenzie (login SSO Office 365, sem usuário/senha via API), mantendo o segredo fora de respostas, logs e da pasta do projeto.

## Requirements

### Requirement: Extrair token da URL moodlemobile
O sistema SHALL aceitar a URL `moodlemobile://token=<base64>` devolvida pelo `launch.php`, decodificar o base64 (alfabeto padrão ou urlsafe, com ou sem padding, ignorando aspas e espaços nas pontas) no formato `sitesecret:::token[:::privatetoken]` e extrair somente o segundo campo como token.

#### Scenario: URL válida sem padding
- **WHEN** a entrada é `moodlemobile://token=` seguido do base64 de `abc:::TOKEN123:::priv` sem `=` no final
- **THEN** o token extraído é `TOKEN123`

#### Scenario: Base64 urlsafe
- **WHEN** o base64 contém `-` ou `_`
- **THEN** a decodificação funciona e o token é extraído

#### Scenario: URL sem token=
- **WHEN** a entrada não contém `token=`
- **THEN** o sistema recusa com a mensagem pedindo a URL `moodlemobile://` completa entre aspas, sem stack trace

#### Scenario: Conteúdo inválido
- **WHEN** o base64 é inválido ou o texto decodificado não tem ao menos dois campos separados por `:::`
- **THEN** o sistema recusa com mensagem de formato inesperado, sem stack trace e sem gravar nada

### Requirement: Persistir token fora do projeto
O sistema SHALL gravar o token cifrado (capability `token-encryption`) em `%USERPROFILE%\.moodle-mcp\token.enc` (criando a pasta), substituindo o anterior, apagar o arquivo legado em texto puro `token` se existir, e confirmar apenas o caminho do arquivo — nunca o valor.

#### Scenario: Gravação bem-sucedida
- **WHEN** um token válido é extraído
- **THEN** `token.enc` contém o token cifrado (nunca em texto puro), e a confirmação mostra o caminho sem o token

#### Scenario: Arquivo legado removido na gravação
- **WHEN** um token é gravado e existe o arquivo antigo `%USERPROFILE%\.moodle-mcp\token`
- **THEN** o arquivo antigo é apagado e só `token.enc` permanece

### Requirement: Configurar token pela linha de comando
O executável SHALL, quando chamado como `moodle-mcp.exe token "<url>"`, gravar o token, imprimir a confirmação e encerrar sem iniciar o servidor MCP. Código de saída 0 em sucesso e diferente de 0 em erro.

#### Scenario: Primeiro uso pelo terminal
- **WHEN** o usuário roda `moodle-mcp.exe token "moodlemobile://token=..."` com URL válida
- **THEN** o token é gravado, o processo termina com código 0 e nenhum protocolo MCP é iniciado

#### Scenario: Argumento ausente
- **WHEN** o usuário roda `moodle-mcp.exe token` sem URL
- **THEN** o processo imprime como usar e termina com código diferente de 0

### Requirement: Resolver token em ordem de precedência
Para cada chamada à API, o sistema SHALL usar a variável de ambiente `MOODLE_TOKEN` se definida e não vazia; senão, o token decifrado de `token.enc`; senão, o conteúdo (sem espaços nas pontas) do arquivo legado `token`, que SHALL ser migrado para `token.enc` e apagado nesse momento.

#### Scenario: Variável de ambiente tem precedência
- **WHEN** `MOODLE_TOKEN` está definida e `token.enc` também existe
- **THEN** o valor da variável é usado

#### Scenario: Token cifrado
- **WHEN** `MOODLE_TOKEN` não está definida e `token.enc` existe com chave válida
- **THEN** o token decifrado é usado

#### Scenario: Migração do arquivo em texto puro
- **WHEN** só existe o arquivo legado `token` em texto puro
- **THEN** o token é usado, `token.enc` é criado com ele cifrado e o arquivo `token` é apagado

#### Scenario: Sem token configurado
- **WHEN** nem a variável, nem `token.enc`, nem o arquivo legado existem
- **THEN** a operação falha com mensagem explicando como configurar o token (tool `configurar_token`, comando `token` ou `MOODLE_TOKEN`), sem stack trace

### Requirement: Token nunca exposto
O sistema SHALL NOT incluir o token em resultados de tools, mensagens de erro ou logs, inclusive quando ele aparece em URLs de download.

#### Scenario: Erro em download
- **WHEN** o download de um arquivo falha
- **THEN** a mensagem de erro mostra o nome do arquivo e o status HTTP, mas não a URL com `token=`
