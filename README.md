# moodle-mcp

Servidor **MCP** (Model Context Protocol) que deixa o Claude, ou outro cliente MCP, consultar o
Moodle da Mackenzie (`graduacao.mackenzie.br`). Ele é distribuído como um zip para Windows x64
(`moodle-mcp-1.0.1-windows-x64.zip`, ~50 MB). Dentro dele, a pasta `moodle-mcp\` traz o
`moodle-mcp.exe` e um Java embutido, então roda **sem Java instalado**.

> Copie a **pasta inteira**: o `.exe` precisa das pastas `app\` e `runtime\` ao lado dele.

É o sucessor do script `moodle.py`. Ele só faz leituras na API: nunca envia tarefas nem mensagens.

## Tools

| Tool | Parâmetros | O que faz |
|---|---|---|
| `configurar_token` | `url` | Grava o token a partir da URL `moodlemobile://token=...` |
| `perfil` | — | Nome, userid, site e versão do Moodle; serve para conferir o token |
| `listar_cursos` | — | Disciplinas inscritas (`id`, `nome`, `nomeCurto`) |
| `prazos` | `dias` (1–365, padrão 30) | Entregas e eventos do período, com dias e horas restantes |
| `notas` | `cursoId` | Notas do curso (`Total do curso`, ou `--` quando ainda não há nota) |
| `conteudo_curso` | `cursoId` | Seções → módulos → arquivos, com `id` de cada arquivo, datas (`publicadoEm`, `modificadoEm`), tipo e descrições |
| `baixar_arquivos_curso` | `cursoId`, `destino` opcional | Baixa todos os arquivos para `<destino>\<curso>\<NN - seção>\` |
| `baixar_arquivos` | `cursoId`, `ids`, `destino` opcional | Baixa só os arquivos escolhidos (ids do `conteudo_curso`), nas mesmas pastas |

### Baixar arquivos específicos

Peça em linguagem natural, sempre dizendo a disciplina:

- "Baixe o PDF da última aula de Circuitos Digitais"
- "Baixe o PDF de Circuitos Digitais do dia 12/03"
- "Baixe o arquivo `lista3.pdf` de Análise de Dados"
- "Baixe o PDF mais recente de Cálculo"

O Claude acha a disciplina (`listar_cursos`), lê o conteúdo dela (`conteudo_curso`) e escolhe pelos
metadados. "Última aula" e "mais recente" usam a data de publicação mais nova. "Do dia 12/03" usa as datas
e os textos das seções e módulos, e o nome serve para "o arquivo X". Se houver mais de um candidato
parecido, ele pergunta antes. Depois chama `baixar_arquivos` só com os escolhidos. O resultado mostra
onde cada arquivo ficou.

O arquivo vai para a mesma pasta e com o mesmo nome que teria no download completo. Por isso, baixar o
curso inteiro antes ou depois não gera cópia duplicada.

Sobre o `baixar_arquivos_curso`:

- Arquivos que já existem com o mesmo tamanho são pulados.
- Se dois módulos da mesma seção tiverem arquivos com o mesmo nome, o segundo recebe ` (<id do módulo>)` no nome.
- Nomes inválidos no Windows são corrigidos automaticamente.
- Em cursos grandes ele demora, porque baixa **um arquivo por vez**. O servidor da Mackenzie derruba rajadas de requisições.

### Escolher onde salvar

Os downloads vão para a **pasta padrão**, a não ser que você peça outra no chat:

- "Baixe os arquivos de Circuitos Digitais" → vão para a pasta padrão;
- "Baixe os arquivos de Circuitos Digitais em `D:\Faculdade`" → o Claude passa `destino` e eles vão para `D:\Faculdade\<curso>\...`.

A pasta padrão é `%USERPROFILE%\Documents\Moodle`. Para mudá-la de vez, defina `MOODLE_DOWNLOAD_DIR` na configuração do cliente MCP (veja a seção 2).
O resultado do download sempre informa a pasta final.

## 1. Pegar o token

O login é SSO Office 365, então usuário e senha não funcionam pela API. O caminho é o fluxo
oficial do app móvel:

1. Já logado no Moodle, abra o DevTools (F12), vá à aba **Network** e marque **Preserve log**/**Keep Log**.
2. Abra esta URL na mesma aba que você está no moodle (ou seja, não crie uma nova):

   ```
   https://graduacao.mackenzie.br/admin/tool/mobile/launch.php?service=moodle_mobile_app&passport=656&urlscheme=moodlemobile
   ```

3. O navegador não consegue abrir `moodlemobile://`. Isso é esperado.
4. No Network, abra a requisição `launch.php`, vá em **Response Headers** e copie o valor de `Location:`.
5. Salve o token de **uma** destas formas:

   ```powershell
   .\moodle-mcp.exe token "moodlemobile://token=eyJ..."
   ```

   - pelo chat, pedindo ao Claude para usar a tool `configurar_token` com a URL;
   - ou definindo a variável de ambiente `MOODLE_TOKEN` com o token já decodificado.

Se `MOODLE_TOKEN` estiver definida, ela tem precedência sobre o arquivo.
O token não expira sozinho: só deixa de valer se você trocar a senha ou se o administrador o revogar.

> ⚠️ O token dá **acesso total à sua conta** pela API. Não faça commit dele, não cole em chats e não compartilhe os arquivos abaixo.

### Como o token é guardado

O token é salvo **criptografado**. Não é preciso instalar nada nem digitar senha.

| O quê | Onde |
|---|---|
| Token cifrado | `%USERPROFILE%\.moodle-mcp\token.enc` |
| Par de chaves RSA-3072 | `%LOCALAPPDATA%\moodle-mcp\chaves\chave-privada.pem` e `chave-publica.pem` |

- Na primeira vez que você salva o token, o `moodle-mcp.exe` gera o par de chaves sozinho e restringe a pasta das chaves ao seu usuário do Windows.
- O token é cifrado com AES-256-GCM, e a chave AES é cifrada com a chave pública RSA (OAEP/SHA-256).
- Quem usava a versão anterior tinha o token em texto puro, em `%USERPROFILE%\.moodle-mcp\token`. Esse arquivo é cifrado e apagado automaticamente no primeiro uso.

**O que isso protege:** vazamento só do arquivo do token, por exemplo num commit, num backup ou numa sincronização da pasta do perfil com o OneDrive. Sem a chave, que fica em outra pasta, o `token.enc` não serve para nada.

**O que não protege:** a chave privada é um arquivo sem senha. Quem tiver acesso ao seu usuário do Windows, ou copiar **as duas** pastas, consegue decifrar o token. A variável `MOODLE_TOKEN`, se você usar, continua em texto puro.

**Perdeu ou apagou as chaves?** O servidor responde "Não foi possível decifrar o token… Configure o token de novo". Basta salvar o token outra vez (passo 5 acima): um novo par de chaves é gerado.

## 2. Registrar no cliente MCP

Extraia o zip numa pasta fixa, por exemplo `C:\Ferramentas\`. O executável fica em
`C:\Ferramentas\moodle-mcp\moodle-mcp.exe`.

**Claude Desktop**: edite `%APPDATA%\Claude\claude_desktop_config.json` e reinicie o app:

```json
{
  "mcpServers": {
    "moodle": {
      "command": "C:\\Ferramentas\\moodle-mcp\\moodle-mcp.exe"
    }
  }
}
```

**Claude Code**:

```powershell
claude mcp add moodle -- C:\Ferramentas\moodle-mcp\moodle-mcp.exe
```

### Variáveis de ambiente (opcionais)

| Variável | Padrão | Uso |
|---|---|---|
| `MOODLE_TOKEN` | — | Token, com precedência sobre o arquivo |
| `MOODLE_SITE` | `https://graduacao.mackenzie.br` | Outro Moodle |
| `MOODLE_DOWNLOAD_DIR` | `%USERPROFILE%\Documents\Moodle` | Pasta padrão do `baixar_arquivos_curso` |

No Claude Desktop, essas variáveis entram em `"env": { "MOODLE_DOWNLOAD_DIR": "D:\\Faculdade" }`, ao lado de `"command"`.

### Windows SmartScreen

O `.exe` não é assinado. Na primeira execução o Windows pode mostrar "O Windows protegeu o computador".
Para seguir, clique em **Mais informações** e depois em **Executar assim mesmo**.

## 3. Compilar

### Pré-requisito (só na máquina que compila)

- Um **JDK 25** em `JAVA_HOME`. Ele já traz o `jlink` e o `jpackage`.
- Este projeto foi testado com o GraalVM CE 25.0.5.1. Com ele, o JIT Graal (~35 MB) fica de fora do runtime embutido.

### Testes

```powershell
$env:JAVA_HOME = "C:\caminho\do\jdk-25"
.\gradlew.bat test          # testes unitários e de tools contra um Moodle falso local
.\gradlew.bat smokeTest     # sobe o servidor de verdade (jar) e conversa via stdio
```

### Gerar o `.exe`

```powershell
.\gradlew.bat distZip
```

O comando gera:

- `build\dist\moodle-mcp\`: a pasta com `moodle-mcp.exe`, `app\` e `runtime\`;
- `build\dist\moodle-mcp-1.0.1-windows-x64.zip`: a mesma pasta, zipada, para distribuir.

Para conferir o `.exe` sem Java no ambiente:

```powershell
.\scripts\smoke-test.ps1
```

```powershell
.\gradlew.bat smokeTest "-PmcpExe=$PWD\build\dist\moodle-mcp\moodle-mcp.exe"
```

O primeiro faz o handshake e o `tools/list`. O segundo roda o protocolo completo contra um Moodle falso.

Os testes nunca acessam o Moodle real. Para testar com a sua conta, registre o `.exe` no Claude e
peça `perfil`, `listar_cursos` e `prazos`.

## Estrutura

```
src/main/java/com/gabrielaraujo/mcp/moodle/
├── Main.java           # entrada: subcomando `token` ou servidor MCP stdio
├── MoodleTools.java    # as 7 tools MCP
├── MoodleClient.java   # HTTP: POST da API, retry/backoff, 1 requisição por vez, downloads
├── TokenStore.java     # extrair/gravar/resolver o token
├── NomesArquivo.java   # nomes seguros para Windows, colisões
├── Resultados.java     # records devolvidos pelas tools
└── Beans.java          # produtor CDI do TokenStore
```
