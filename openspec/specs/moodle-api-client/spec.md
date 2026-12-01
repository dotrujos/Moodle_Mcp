# moodle-api-client Specification

## Purpose

Acesso somente leitura à API REST de Web Services do Moodle da Mackenzie, tolerante às quedas de conexão do servidor sob rajada, com erros do Moodle traduzidos em mensagens legíveis.

## Requirements

### Requirement: Chamada de web service
O sistema SHALL chamar funções da API por POST form-encoded em `<site>/webservice/rest/server.php` com `wstoken`, `wsfunction`, `moodlewsrestformat=json` e os parâmetros da função. O site padrão SHALL ser `https://graduacao.mackenzie.br`, configurável por `MOODLE_SITE`.

#### Scenario: Chamada bem-sucedida
- **WHEN** a função `core_webservice_get_site_info` é chamada com token válido
- **THEN** o JSON da resposta é devolvido ao chamador

#### Scenario: Site alternativo
- **WHEN** `MOODLE_SITE` aponta para outra URL
- **THEN** as chamadas vão para `<MOODLE_SITE>/webservice/rest/server.php`

### Requirement: Exceções do Moodle viram erro legível
Quando a resposta JSON for um objeto com o campo `exception`, o sistema SHALL falhar a operação com a mensagem `Erro do Moodle [<errorcode>]: <message>`.

#### Scenario: Token inválido
- **WHEN** o Moodle responde `{"exception": "...", "errorcode": "invalidtoken", "message": "Token inválido"}`
- **THEN** a operação falha com `Erro do Moodle [invalidtoken]: Token inválido`

### Requirement: Retry com backoff para leituras
O sistema SHALL repetir até 4 vezes, com backoff exponencial (base 2 s), requisições que falharem por erro de conexão/timeout ou status 429, 500, 502, 503 ou 504. Esse retry SHALL ser aplicado somente a funções de leitura.

#### Scenario: Servidor derruba a conexão uma vez
- **WHEN** a primeira tentativa recebe 503 e a segunda 200
- **THEN** a operação conclui com sucesso usando a segunda resposta

#### Scenario: Falha persistente
- **WHEN** as 5 tentativas recebem 503
- **THEN** a operação falha informando o status HTTP

#### Scenario: Erro HTTP sem retry
- **WHEN** a resposta é 404 ou 403
- **THEN** a operação falha imediatamente, sem novas tentativas

### Requirement: Uma requisição por vez
O sistema SHALL serializar as requisições ao Moodle (no máximo uma em andamento), para não provocar o bloqueio por rajada.

#### Scenario: Tools chamadas em paralelo
- **WHEN** o cliente MCP dispara duas tools ao mesmo tempo
- **THEN** as requisições HTTP ao Moodle acontecem uma após a outra

### Requirement: Download de arquivo autenticado por token
O sistema SHALL baixar arquivos reescrevendo `/pluginfile.php/` para `/webservice/pluginfile.php/` (sem duplicar o prefixo se já existir), enviando o token como parâmetro `token` e gravando o corpo em streaming no disco, sem carregá-lo inteiro na memória.

#### Scenario: URL sem prefixo webservice
- **WHEN** a `fileurl` é `https://site/pluginfile.php/1/mod_resource/content/0/a.pdf`
- **THEN** o GET vai para `https://site/webservice/pluginfile.php/1/mod_resource/content/0/a.pdf?token=...`

#### Scenario: URL já com prefixo
- **WHEN** a `fileurl` já contém `/webservice/pluginfile.php/`
- **THEN** a URL não é alterada além do parâmetro `token`

#### Scenario: Download interrompido
- **WHEN** a conexão cai no meio do download
- **THEN** nenhum arquivo parcial fica no caminho final
