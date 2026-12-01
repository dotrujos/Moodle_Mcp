# Spec Delta

## MODIFIED Requirements

### Requirement: Persistir token fora do projeto
O sistema SHALL gravar o token cifrado (capability `token-encryption`) em `%USERPROFILE%\.moodle-mcp\token.enc` (criando a pasta), substituindo o anterior, apagar o arquivo legado em texto puro `token` se existir, e confirmar apenas o caminho do arquivo — nunca o valor.

#### Scenario: Gravação bem-sucedida
- **WHEN** um token válido é extraído
- **THEN** `token.enc` contém o token cifrado (nunca em texto puro), e a confirmação mostra o caminho sem o token

#### Scenario: Arquivo legado removido na gravação
- **WHEN** um token é gravado e existe o arquivo antigo `%USERPROFILE%\.moodle-mcp\token`
- **THEN** o arquivo antigo é apagado e só `token.enc` permanece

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
