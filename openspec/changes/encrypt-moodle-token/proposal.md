# Proposal

## Why

Hoje o token do Moodle fica em texto puro em `%USERPROFILE%\.moodle-mcp\token`. Qualquer um que copiar esse arquivo, por exemplo num commit, backup ou sincronização de nuvem, ganha acesso total à conta. Cifrar o token com RSA reduz esse risco sem perder o "plug n play": o próprio `moodle-mcp.exe` gera as chaves, sem instalar nada e sem pedir senha.

## What Changes

- Na primeira gravação do token, o servidor gera um par de chaves **RSA** com o próprio Java. A chave privada fica num arquivo comum, sem senha, decisão do usuário. Nada a instalar e nenhuma senha a digitar.
- As chaves ficam numa pasta **separada** do token (`%LOCALAPPDATA%\moodle-mcp\chaves\`). Assim, copiar só a pasta do token não basta para recuperá-lo.
- O token passa a ser gravado **cifrado** em `%USERPROFILE%\.moodle-mcp\token.enc`, tanto pela tool `configurar_token` quanto pelo comando `moodle-mcp.exe token`, e é decifrado em memória a cada uso.
- **Migração automática**: se existir o arquivo antigo `token` em texto puro, ele é cifrado no primeiro uso e o arquivo em texto puro é apagado.
- Chave ausente, trocada ou corrompida gera um erro claro, que pede para configurar o token de novo. A chave nunca é regenerada silenciosamente por cima de um token existente.
- `MOODLE_TOKEN` continua aceita como alternativa (texto puro, sob responsabilidade do usuário) e mantém a precedência.
- **Downloads**: o comportamento não muda. O `destino` por chamada continua opcional e, sem ele, a pasta padrão é usada. Só melhora a descrição da tool, para o Claude saber quando passar `destino`, e o README, para explicar como escolher a pasta pelo chat.
- **Limitação assumida**: com a chave privada num arquivo sem senha, quem copiar as duas pastas (ou tiver acesso ao seu usuário do Windows) consegue decifrar o token. A proteção vale contra vazamento só do arquivo do token.

## Capabilities

### New Capabilities
- `token-encryption`: geração e guarda do par de chaves RSA e o formato do token cifrado em disco.

### Modified Capabilities
- `moodle-auth`: "Persistir token fora do projeto" passa a gravar o token cifrado em `token.enc`. "Resolver token em ordem de precedência" passa a decifrar o arquivo e a migrar o arquivo legado em texto puro.

## Impact

- **Código**: `TokenStore` (gravar e resolver), uma classe nova de criptografia, `Main` (comando `token`), testes de `TokenStore`/tools, a descrição da tool `baixar_arquivos_curso` e o README.
- **Dependências**: nenhuma nova. RSA, OAEP e AES-GCM vêm do módulo `java.base`, que já está no runtime do `jlink`.
- **Compatibilidade**: o token em texto puro de quem já usa é migrado sozinho. Não muda nenhuma interface MCP.
- **Distribuição**: o zip e o `.exe` não mudam de formato. É preciso gerar e distribuir uma nova versão.
