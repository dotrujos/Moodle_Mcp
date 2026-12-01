# Design

## Context

- Hoje `TokenStore` (`src/main/java/.../TokenStore.java`) grava e lê o token em texto puro em `<home>\.moodle-mcp\token`. Ele recebe `env` e `home` pelo construtor, para os testes, e é usado pela `Main` (comando `token`), pelo produtor CDI `Beans` (com `moodle.home` só nos testes) e pelo `MoodleClient` a cada requisição.
- A distribuição é um runtime `jlink` com módulos fixos no `build.gradle.kts`. RSA, OAEP, AES-GCM e o `SecureRandom` estão no `java.base` (provider SunJCE), então não é preciso módulo novo.
- O usuário escolheu deixar a **chave privada em arquivo sem senha**. A proteção é contra vazamento só do arquivo do token, não contra quem tem acesso ao usuário do Windows (ver Risks).
- Downloads: o comportamento fica como está (decisão do usuário). Muda só a documentação e a descrição da tool.
- Requisitos: `specs/token-encryption` (nova) e `specs/moodle-auth` (MODIFIED).

## Goals / Non-Goals

**Goals:**
- O token nunca fica em texto puro em disco quando configurado pelo `moodle-mcp`.
- Tudo automático na primeira gravação: geração de chaves, cifragem e migração do arquivo antigo.
- Erros de chave sempre com mensagem clara, sem stack trace e sem conteúdo sensível.

**Non-Goals:**
- Proteger contra quem tem acesso ao perfil do Windows (exigiria senha ou o cofre do Windows, opções que o usuário descartou).
- Cifrar o `MOODLE_TOKEN` da variável de ambiente.
- Rotação automática de chaves.
- Qualquer mudança de comportamento no `baixar_arquivos_curso`.

## Decisions

### D1. Criptografia híbrida: AES-256-GCM + RSA-OAEP
O token é cifrado com uma chave AES-256 aleatória por gravação, usando GCM com IV de 12 bytes aleatório. Essa chave AES é cifrada com a pública RSA usando `RSA/ECB/OAEPPadding` com `OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA256, PSource.PSpecified.DEFAULT)` explícito (a string padrão do Java usaria MGF1-SHA1).
- Por quê: o requisito é RSA, e o híbrido é o padrão para RSA. Não limita o tamanho do conteúdo, o GCM autentica (arquivo adulterado falha em vez de virar lixo) e a cifragem é não determinística por construção.
- *Alternativa*: RSA-OAEP direto no token. Rejeitada: funcionaria para os ~32 bytes atuais, mas limita o tamanho a ~318 bytes, não autentica um formato extensível e não é o uso recomendado.

### D2. Chave RSA de 3072 bits
`KeyPairGenerator.getInstance("RSA")` com `initialize(3072, SecureRandom)`. Equivale a ~128 bits de segurança (recomendação NIST para depois de 2030). A geração leva <1 s e acontece uma vez só.

### D3. Arquivos e formatos
- Chaves em `%LOCALAPPDATA%\moodle-mcp\chaves\`:
  - `chave-privada.pem`: PKCS#8, `-----BEGIN PRIVATE KEY-----`;
  - `chave-publica.pem`: X.509 SubjectPublicKeyInfo, `-----BEGIN PUBLIC KEY-----`.
  - PEM gerado com `Base64.getMimeEncoder(64, "\n")`, sem APIs internas do JDK.
- `%LOCALAPPDATA%` vem da variável de ambiente; se ela não existir, usa `<home>\AppData\Local`. Ficar fora de `%USERPROFILE%\.moodle-mcp` atende ao requisito "chaves separadas", e o `LOCALAPPDATA` não sincroniza com o perfil móvel nem com o OneDrive.
- Token em `%USERPROFILE%\.moodle-mcp\token.enc`, numa única linha de texto:
  `moodle-mcp-enc-v1:<b64 chave AES cifrada>:<b64 IV>:<b64 texto cifrado+tag>`. O prefixo de versão permite trocar o formato no futuro.
- Gravações atômicas: escreve em `*.tmp` e faz `Files.move(ATOMIC_MOVE, REPLACE_EXISTING)`, para não deixar `token.enc` ou chave pela metade.

### D4. Classe `CofreToken`, sem CDI
Uma classe nova e pura, construída com `Path pastaChaves`:
- `cifrar(String token)`: garante o par de chaves (gera se faltar ou se não passar no teste de ida e volta) e devolve a linha `v1`.
- `decifrar(String linha)`: só lê as chaves e **nunca gera**. Chave ausente, PEM inválido, chave errada ou tag GCM inválida viram `MoodleException` com a mensagem "Não foi possível decifrar o token (…caminhos…). Configure o token de novo." Nenhum conteúdo entra nela.
- `TokenStore` passa a receber também a pasta de chaves (via `env LOCALAPPDATA` no `padrao()`, e `moodle.keys-dir` só nos testes, pelo `Beans`). Ele usa o `CofreToken` em `salvar` (grava `token.enc` e apaga o `token` legado) e em `resolver` (env → `token.enc` → `token` legado migrado).

### D5. Migração do arquivo legado
Em `resolver()`, sem `MOODLE_TOKEN`, sem `token.enc` e com o `token` legado presente: lê o legado, cifra, grava `token.enc` e só depois apaga o legado. Se a gravação falhar, retorna erro e mantém o legado intacto, para que nada se perca. Se o legado existir junto com um `token.enc` válido, prevalece o `token.enc` e o legado é apagado.

### D6. ACL só do dono (melhor esforço)
Depois de criar a pasta de chaves e os arquivos, aplica via `AclFileAttributeView` uma ACL com acesso total só para o dono (o usuário atual), sem herança. É Java puro e não exige instalação. Se o sistema de arquivos não suportar ACL, ou se ocorrer qualquer exceção, segue sem ela (é só endurecimento). Isso reduz a exposição para outras contas da mesma máquina, mas não muda a limitação principal.

### D7. Downloads: só descrição e documentação
- A descrição da tool `baixar_arquivos_curso` e do `@ToolArg destino` passa a dizer que o Claude só deve passar `destino` quando o usuário pedir uma pasta, e que, sem ele, usa a pasta padrão (indicando qual).
- O README ganha uma seção "Escolher onde salvar", com exemplos de pedido no chat e o `MOODLE_DOWNLOAD_DIR`.
- O código de download não muda.

## Risks / Trade-offs

- [Chave privada sem senha no mesmo usuário] → quem tem acesso ao perfil do Windows (ou copia `.moodle-mcp` e `AppData\Local\moodle-mcp` juntos) decifra o token. Escolha do usuário, documentada no README. As alternativas mais fortes (cofre do Windows, `.p12` com senha) ficam registradas para uma evolução futura.
- [Usuário apaga ou perde as chaves] → o token fica ilegível. A mensagem orienta a reconfigurar (um comando ou uma tool), o que gera um par novo.
- [Backup só da pasta do token] → é exatamente o caso protegido. Restaurar numa máquina nova exige reconfigurar o token, o que é aceitável.
- [ACL não aplicada] → só perde o endurecimento extra. O comportamento continua correto.
- [Token visível no chat ao usar `configurar_token`] → fora do escopo da criptografia em disco. O README continua recomendando o comando no terminal.

## Migration Plan

1. Nova versão do zip. Basta substituir a pasta `moodle-mcp\` e reiniciar o Claude.
2. Na primeira chamada que precisar do token, o `token` legado é cifrado para `token.enc` e apagado, sem ação do usuário.
3. Rollback: a versão anterior não lê `token.enc`. Para voltar, é preciso reconfigurar o token com a versão antiga, que grava de novo em texto puro.
