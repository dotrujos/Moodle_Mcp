# Tasks

## 1. Criptografia (`token-encryption`)

- [x] 1.1 Criar `CofreToken` (D1–D4): geração RSA-3072, PEM PKCS#8/X.509, AES-256-GCM + RSA-OAEP-SHA256 com `OAEPParameterSpec` explícito, formato `moodle-mcp-enc-v1:...`, gravação atômica, `decifrar` que nunca gera chaves; verificar com testes JUnit: ida e volta, duas cifragens do mesmo token diferem, linha não contém o token nem o base64 dele, chaves existentes reutilizadas, chave privada apagada → erro sem criar chave, chave de outro par → erro, linha adulterada (tag GCM) → erro, mensagens sem conteúdo sensível
- [x] 1.2 Aplicar ACL só do dono na pasta e nos arquivos de chave (D6, melhor esforço); verificar com teste que, num diretório temporário NTFS, a ACL resultante tem uma única entrada para o usuário atual, e que uma falha na ACL não impede a gravação (simulada)

## 2. Token cifrado (`moodle-auth`)

- [x] 2.1 Integrar o `CofreToken` ao `TokenStore`: pasta de chaves (`LOCALAPPDATA` ou `<home>\AppData\Local`, mais o construtor de teste), `salvar` grava `token.enc` e apaga o `token` legado, `resolver` faz env → `token.enc` → migração do legado (D5); atualizar `TokenStoreTest` e verificar com os cenários do spec `moodle-auth`: precedência do env, token cifrado, migração (legado apagado só depois de `token.enc` gravado), legado mantido se a gravação falhar, sem token → mensagem de configuração
- [x] 2.2 Ajustar `Beans` (`moodle.keys-dir` só para testes) e o `%test` do `application.properties`; atualizar `TesteToken`, `MoodleToolsTest` e `Main.comandoToken`; verificar que `.\gradlew.bat test` passa e que `configurar_token` e o comando `token` produzem `token.enc` sem token em texto puro na saída

## 3. Downloads (documentação)

- [x] 3.1 Atualizar as descrições da tool `baixar_arquivos_curso` e do argumento `destino` (D7); verificar no `tools/list` do `McpStdioIT` que a descrição de `destino` cita a pasta padrão e o uso só quando o usuário pede

## 4. Distribuição e verificação ponta a ponta

- [x] 4.1 Estender o `McpStdioIT` com um cenário sem `MOODLE_TOKEN`: rodar `<exe> token "<url de teste>"` com `USERPROFILE` e `LOCALAPPDATA` temporários, conferir que existem `token.enc` e as duas chaves e não existe `token`, depois chamar `perfil` pelo stdio contra o stub e conferir que o `wstoken` recebido pelo stub é o token de teste; verificar com `.\gradlew.bat smokeTest` (jar) e `.\gradlew.bat smokeTest "-PmcpExe=..."` (`.exe` do `distZip`)
- [x] 4.2 Verificar a migração no `.exe`: gravar um `token` legado em texto puro num `USERPROFILE` temporário, chamar `perfil` via stdio contra o stub e conferir que o `token` sumiu e o `token.enc` apareceu
- [x] 4.3 Atualizar o README: seção de segurança do token (onde ficam `token.enc` e as chaves, o que a criptografia protege e o que não protege, como reconfigurar se perder a chave) e a seção "Escolher onde salvar" (D7); verificar que os caminhos citados batem com os que o teste 4.1 conferiu

## 5. Verificação integrada

- [x] 5.1 Rodar `.\gradlew.bat test`, `.\gradlew.bat distZip`, `.\scripts\smoke-test.ps1` e o `smokeTest` contra o `.exe`; verificar que tudo passa
- [x] 5.2 Pedir ao usuário que reinstale a pasta `moodle-mcp\` e confira, com a conta real, que `perfil` funciona e que `%USERPROFILE%\.moodle-mcp\token` foi trocado por `token.enc`; nenhum agente chama o Moodle real por conta própria

## Workflow follow-up

- Arquivar a change depois do teste do usuário (`npx openspec archive encrypt-moodle-token`).
