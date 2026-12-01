# token-encryption Specification

## Purpose

Proteger o token do Moodle guardado em disco com criptografia RSA, gerando e guardando as chaves automaticamente no próprio servidor, sem instalação nem senha.

## Requirements

### Requirement: Par de chaves RSA gerado automaticamente
Na primeira vez que precisar cifrar um token e não existir par de chaves, o sistema SHALL gerar um par RSA de no mínimo 3072 bits com o próprio runtime embutido e gravá-lo em `%LOCALAPPDATA%\moodle-mcp\chaves\`, sem pedir senha nem depender de software instalado.

#### Scenario: Primeiro token gravado
- **WHEN** um token é configurado e a pasta de chaves não existe
- **THEN** são criados os arquivos de chave pública e privada e o token é cifrado com a chave pública recém-gerada

#### Scenario: Chaves já existentes
- **WHEN** um token é configurado e o par de chaves já existe e é válido
- **THEN** o par existente é reutilizado, sem gerar outro

### Requirement: Chaves separadas do token
Os arquivos de chave SHALL ficar numa pasta diferente da pasta do token, e nenhum deles SHALL conter o token.

#### Scenario: Cópia só da pasta do token
- **WHEN** alguém copia apenas `%USERPROFILE%\.moodle-mcp\`
- **THEN** a cópia contém o token cifrado, mas nenhuma chave capaz de decifrá-lo

### Requirement: Token cifrado em disco
O token SHALL ser gravado cifrado em `%USERPROFILE%\.moodle-mcp\token.enc`, num formato com identificador de versão. O conteúdo do arquivo SHALL NOT conter o token em texto puro nem em base64 simples.

#### Scenario: Conteúdo do arquivo
- **WHEN** o token `TOKEN123` é gravado
- **THEN** `token.enc` existe, não contém `TOKEN123` nem o base64 de `TOKEN123`, e decifrá-lo com a chave privada devolve `TOKEN123`

#### Scenario: Cifragem não determinística
- **WHEN** o mesmo token é gravado duas vezes
- **THEN** o conteúdo de `token.enc` é diferente nas duas gravações

### Requirement: Chave inválida não regenera silenciosamente
Se existir `token.enc` mas a chave privada estiver ausente, corrompida ou não decifrar o arquivo, o sistema SHALL falhar com mensagem pedindo para configurar o token de novo, sem stack trace, e SHALL NOT gerar um novo par de chaves durante a leitura.

#### Scenario: Chave privada apagada
- **WHEN** `token.enc` existe e o arquivo da chave privada foi apagado
- **THEN** a operação falha com mensagem orientando a configurar o token de novo, e nenhuma chave é criada

#### Scenario: Reconfiguração após perda da chave
- **WHEN** depois disso o usuário configura o token de novo
- **THEN** um novo par de chaves é gerado, o `token.enc` é regravado com ele e as chamadas voltam a funcionar

### Requirement: Material de chave nunca exposto
O sistema SHALL NOT incluir chaves, token decifrado ou conteúdo de `token.enc` em resultados de tools, mensagens de erro ou logs.

#### Scenario: Falha de decifragem
- **WHEN** a decifragem falha
- **THEN** a mensagem cita apenas os caminhos dos arquivos envolvidos, sem conteúdo
