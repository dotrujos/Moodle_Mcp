# AGENTS.md

Instruções para agentes de código (Claude Code, Codex, Copilot etc.) que trabalham neste repositório.

## Regras de commit

### Formato: Conventional Commits

Toda mensagem de commit segue o [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/):

```
<tipo>[escopo opcional][!]: <descrição>

[corpo opcional]

[rodapé(s) opcional(is)]
```

Tipos aceitos:

| Tipo | Quando usar |
|---|---|
| `feat` | Nova funcionalidade (por exemplo, uma tool MCP nova) |
| `fix` | Correção de bug |
| `docs` | Só documentação (README, specs do OpenSpec) |
| `refactor` | Mudança de código que não corrige bug nem adiciona funcionalidade |
| `test` | Adição ou ajuste de testes |
| `build` | Gradle, jlink, jpackage, dependências |
| `ci` | Pipelines de CI |
| `perf` | Melhoria de desempenho |
| `style` | Formatação, sem mudança de comportamento |
| `chore` | Manutenção que não se encaixa nos tipos acima (licença, `.gitignore`) |
| `revert` | Reverte um commit anterior |

Escopos sugeridos: `auth`, `client`, `tools`, `dist`, `openspec`.

Mudanças incompatíveis levam `!` depois do tipo/escopo e um rodapé `BREAKING CHANGE: <explicação>`.

### Idioma e estilo

- A mensagem inteira (título, corpo e rodapés) fica em **inglês**, mesmo que o código, o README ou a conversa estejam em português.
- Título no modo imperativo (`add`, `fix`, `remove`, e não `added`/`adds`), com a primeira letra minúscula, sem ponto final e com no máximo 72 caracteres.
- O corpo é opcional. Use-o para explicar **o quê** mudou e **por quê**, e quebre as linhas em cerca de 72 caracteres.
- Um commit por mudança lógica. Não misture refatoração com funcionalidade nova.

Exemplos:

```
feat(tools): add prazos filter by course
fix(client): retry on HTTP 503 with backoff
chore: add GNU GPL v2 license
```

### Autoria

- Os commits deste repositório são feitos com a conta pessoal
- **Nunca** use o e-mail corporativo do `~/.gitconfig` global. Antes do primeiro commit, confira com `git config user.email`. Se não for o e-mail pessoal, configure-o localmente (`git config user.email gabriel.araujo2902@outlook.com`), e não no global.

### Segurança e fluxo

- Não faça commit nem push sem o usuário pedir.
- Nunca faça commit de segredos: token do Moodle (`%USERPROFILE%\.moodle-mcp\token`, `MOODLE_TOKEN`), `.claude/settings.local.json`, arquivos `.env`.
- Não versione artefatos de build (`build/`, `.gradle/`).
- Não reescreva histórico já publicado (`push --force`, `rebase` de commits enviados) sem pedido explícito.
