package com.gabrielaraujo.mcp.moodle;

import com.fasterxml.jackson.databind.JsonNode;
import com.gabrielaraujo.mcp.moodle.Resultados.Arquivo;
import com.gabrielaraujo.mcp.moodle.Resultados.Conteudo;
import com.gabrielaraujo.mcp.moodle.Resultados.Curso;
import com.gabrielaraujo.mcp.moodle.Resultados.Cursos;
import com.gabrielaraujo.mcp.moodle.Resultados.Modulo;
import com.gabrielaraujo.mcp.moodle.Resultados.Nota;
import com.gabrielaraujo.mcp.moodle.Resultados.Notas;
import com.gabrielaraujo.mcp.moodle.Resultados.Perfil;
import com.gabrielaraujo.mcp.moodle.Resultados.Prazo;
import com.gabrielaraujo.mcp.moodle.Resultados.Prazos;
import com.gabrielaraujo.mcp.moodle.Resultados.ItemBaixado;
import com.gabrielaraujo.mcp.moodle.Resultados.RelatorioDownload;
import com.gabrielaraujo.mcp.moodle.Resultados.ResultadoSelecao;
import com.gabrielaraujo.mcp.moodle.Resultados.Secao;
import com.gabrielaraujo.mcp.moodle.Resultados.TokenConfigurado;
import io.quarkiverse.mcp.server.Tool;
import io.quarkiverse.mcp.server.ToolArg;
import io.quarkiverse.mcp.server.ToolCallException;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/** Tools MCP: só leitura, exceto gravar o token local. */
@ApplicationScoped
public class MoodleTools {

    static final int LIMITE_PAGINA = 50;
    private static final int MAX_PAGINAS = 40;

    @Inject
    MoodleClient moodle;

    @Inject
    TokenStore tokenStore;

    @ConfigProperty(name = "moodle.download-dir")
    Optional<String> downloadDir;

    /** userid por token, para não repetir core_webservice_get_site_info a cada tool. */
    private final Map<String, Long> userIds = new ConcurrentHashMap<>();

    @Tool(name = "configurar_token", description = "Grava o token do app móvel do Moodle a partir da URL "
            + "moodlemobile://token=... (valor do header Location da launch.php). Devolve só o caminho do arquivo.")
    public TokenConfigurado configurarToken(
            @ToolArg(description = "URL completa moodlemobile://token=...") String url) {
        return executar(() -> {
            Path arq = tokenStore.salvar(url);
            userIds.clear();
            return new TokenConfigurado(arq.toString(), "Token salvo.");
        });
    }

    @Tool(name = "perfil", description = "Confere o token e mostra quem é o usuário: nome, userid, site e versão do Moodle.")
    public Perfil perfil() {
        return executar(() -> {
            JsonNode info = moodle.chamar("core_webservice_get_site_info", Map.of());
            return new Perfil(info.path("fullname").asText(), info.path("userid").asLong(),
                    info.path("sitename").asText(), info.path("release").asText("?"));
        });
    }

    @Tool(name = "listar_cursos", description = "Lista as disciplinas em que o usuário está inscrito (id, nome, nome curto). "
            + "O id é usado nas tools notas, conteudo_curso e baixar_arquivos_curso.")
    public Cursos listarCursos() {
        return executar(() -> {
            JsonNode lista = moodle.chamar("core_enrol_get_users_courses", Map.of("userid", meuId()));
            List<Curso> cursos = new ArrayList<>();
            for (JsonNode c : lista) {
                cursos.add(new Curso(c.path("id").asLong(), c.path("fullname").asText(), c.path("shortname").asText()));
            }
            return new Cursos(cursos.size(), cursos);
        });
    }

    @Tool(name = "prazos", description = "Entregas e eventos com prazo de agora até N dias à frente (padrão 30), "
            + "com dias e horas restantes.")
    public Prazos prazos(
            @ToolArg(description = "Quantos dias à frente (1 a 365). Padrão 30.", required = false) Integer dias) {
        int janela = dias == null ? 30 : dias;
        if (janela < 1 || janela > 365) {
            throw new ToolCallException("Parâmetro 'dias' deve estar entre 1 e 365.");
        }
        return executar(() -> {
            Instant agora = Instant.now();
            long de = agora.getEpochSecond();
            long ate = de + janela * 86_400L;
            List<Prazo> prazos = new ArrayList<>();
            Long depoisDe = null;
            for (int pagina = 0; pagina < MAX_PAGINAS; pagina++) {
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("timesortfrom", de);
                params.put("timesortto", ate);
                params.put("limitnum", LIMITE_PAGINA);
                if (depoisDe != null) {
                    params.put("aftereventid", depoisDe);
                }
                JsonNode eventos = moodle.chamar("core_calendar_get_action_events_by_timesort", params).path("events");
                for (JsonNode e : eventos) {
                    prazos.add(prazo(e, agora));
                }
                if (eventos.size() < LIMITE_PAGINA) {
                    break;
                }
                depoisDe = eventos.get(eventos.size() - 1).path("id").asLong();
            }
            return new Prazos(janela, prazos.size(), prazos);
        });
    }

    static Prazo prazo(JsonNode e, Instant agora) {
        long quando = e.path("timesort").asLong();
        long faltam = Math.max(0, quando - agora.getEpochSecond());
        String data = DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                Instant.ofEpochSecond(quando).atZone(ZoneId.systemDefault()).toOffsetDateTime());
        return new Prazo(data, Math.ceilDiv(faltam, 86_400L), Math.ceilDiv(faltam, 3_600L),
                e.path("course").path("shortname").asText(""), e.path("name").asText());
    }

    @Tool(name = "notas", description = "Notas do usuário em um curso (id vem de listar_cursos).")
    public Notas notas(@ToolArg(description = "Id do curso") Long cursoId) {
        long id = validarCurso(cursoId);
        return executar(() -> {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("courseid", id);
            params.put("userid", meuId());
            JsonNode r = moodle.chamar("gradereport_user_get_grade_items", params);
            List<Nota> notas = new ArrayList<>();
            for (JsonNode u : r.path("usergrades")) {
                for (JsonNode item : u.path("gradeitems")) {
                    String nome = texto(item, "itemname");
                    String nota = texto(item, "gradeformatted");
                    notas.add(new Nota(nome.isEmpty() ? "Total do curso" : nome, nota.isEmpty() ? "--" : nota));
                }
            }
            return new Notas(id, notas);
        });
    }

    @Tool(name = "conteudo_curso", description = "Lista seções, módulos e arquivos de uma disciplina (cursoId vem "
            + "de listar_cursos), com o id de cada arquivo, datas de publicação/modificação (publicadoEm, "
            + "modificadoEm), tipo (tipoMime), resumo da seção e descrição do módulo. Use para achar arquivos "
            + "pedidos em linguagem natural: 'a última aula' ou 'o PDF mais recente' = maior publicadoEm; "
            + "'o PDF do dia 12/03' = data ou texto da seção/módulo; 'o arquivo X' = nome. Depois baixe com "
            + "baixar_arquivos usando os ids escolhidos.")
    public Conteudo conteudoCurso(@ToolArg(description = "Id do curso") Long cursoId) {
        long id = validarCurso(cursoId);
        return executar(() -> {
            List<Secao> secoes = new ArrayList<>();
            int indice = 0;
            for (JsonNode s : moodle.chamar("core_course_get_contents", Map.of("courseid", id))) {
                List<Modulo> modulos = new ArrayList<>();
                for (JsonNode m : s.path("modules")) {
                    List<Arquivo> arquivos = new ArrayList<>();
                    for (JsonNode a : m.path("contents")) {
                        if (!texto(a, "fileurl").isEmpty()) {
                            arquivos.add(new Arquivo(PlanoDownload.idArquivo(m, a), a.path("filename").asText(),
                                    a.path("filepath").asText("/"), a.path("filesize").asLong(),
                                    texto(a, "mimetype"), iso(a.path("timecreated").asLong(0)),
                                    iso(a.path("timemodified").asLong(0))));
                        }
                    }
                    modulos.add(new Modulo(m.path("id").asLong(), m.path("modname").asText(), m.path("name").asText(),
                            TextoHtml.textoSimples(texto(m, "description"), TextoHtml.MAX_DESCRICAO), arquivos));
                }
                secoes.add(new Secao(s.path("section").asInt(indice), s.path("name").asText(),
                        TextoHtml.textoSimples(texto(s, "summary"), TextoHtml.MAX_DESCRICAO), modulos));
                indice++;
            }
            return new Conteudo(id, secoes);
        });
    }

    /** Epoch (s) → ISO-8601 no fuso local; 0/ausente → {@code null}. */
    static String iso(long epochSegundos) {
        if (epochSegundos <= 0) {
            return null;
        }
        return DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(
                Instant.ofEpochSecond(epochSegundos).atZone(ZoneId.systemDefault()).toOffsetDateTime());
    }

    @Tool(name = "baixar_arquivos_curso", description = "Baixa todos os arquivos de um curso para "
            + "<destino>\\<nome curto do curso>\\<NN - seção>\\. Sem 'destino', usa a pasta padrão "
            + "(MOODLE_DOWNLOAD_DIR, ou %USERPROFILE%\\Documents\\Moodle). Pula arquivos que já existem com o "
            + "mesmo tamanho. Pode demorar em cursos grandes. O resultado informa a pasta final.")
    public RelatorioDownload baixarArquivosCurso(
            @ToolArg(description = "Id do curso") Long cursoId,
            @ToolArg(description = "Pasta base de destino. Só informe quando o usuário pedir uma pasta específica; "
                    + "caso contrário omita, e a pasta padrão será usada (MOODLE_DOWNLOAD_DIR ou "
                    + "%USERPROFILE%\\Documents\\Moodle).", required = false) String destino) {
        long id = validarCurso(cursoId);
        return executar(() -> {
            Path pastaCurso = pastaCurso(id, destino);
            List<PlanoDownload.Item> plano = PlanoDownload.planejar(
                    moodle.chamar("core_course_get_contents", Map.of("courseid", id)), pastaCurso);
            int baixados = 0;
            int pulados = 0;
            List<String> falhas = new ArrayList<>();
            for (PlanoDownload.Item item : plano) {
                ItemBaixado r = executarItem(item);
                switch (r.status()) {
                    case BAIXADO -> baixados++;
                    case PULADO -> pulados++;
                    default -> falhas.add(r.motivo());
                }
            }
            return new RelatorioDownload(pastaCurso.toString(), baixados, pulados, falhas.size(), falhas);
        });
    }

    static final String BAIXADO = "baixado";
    static final String PULADO = "pulado";
    static final String FALHOU = "falhou";

    @Tool(name = "baixar_arquivos", description = "Baixa só os arquivos escolhidos de uma disciplina. Os 'ids' vêm de "
            + "conteudo_curso: chame-a antes, leia os metadados (nome, publicadoEm, seção, descrição) e escolha o que "
            + "corresponde ao pedido do usuário. Se houver mais de um candidato plausível, pergunte ao usuário antes de "
            + "baixar. Sem 'destino', usa a pasta padrão (MOODLE_DOWNLOAD_DIR, ou %USERPROFILE%\\Documents\\Moodle). "
            + "Os arquivos ficam em <destino>\\<nome curto do curso>\\<NN - seção>\\, com os mesmos nomes do "
            + "download completo; o resultado traz o caminho de cada um.")
    public ResultadoSelecao baixarArquivos(
            @ToolArg(description = "Id do curso") Long cursoId,
            @ToolArg(description = "Ids dos arquivos, exatamente como devolvidos por conteudo_curso "
                    + "(ex.: \"4512:/aula03.pdf\")") List<String> ids,
            @ToolArg(description = "Pasta base de destino. Só informe quando o usuário pedir uma pasta específica; "
                    + "caso contrário omita, e a pasta padrão será usada (MOODLE_DOWNLOAD_DIR ou "
                    + "%USERPROFILE%\\Documents\\Moodle).", required = false) String destino) {
        long id = validarCurso(cursoId);
        List<String> pedidos = ids == null ? List.of()
                : ids.stream().filter(s -> s != null && !s.isBlank()).map(String::strip).distinct().toList();
        if (pedidos.isEmpty()) {
            throw new ToolCallException("Parâmetro 'ids' obrigatório: lista com ao menos um id de conteudo_curso.");
        }
        return executar(() -> {
            Path pastaCurso = pastaCurso(id, destino);
            Map<String, PlanoDownload.Item> porId = new LinkedHashMap<>();
            for (PlanoDownload.Item item : PlanoDownload.planejar(
                    moodle.chamar("core_course_get_contents", Map.of("courseid", id)), pastaCurso)) {
                porId.putIfAbsent(item.id(), item);
            }
            List<ItemBaixado> itens = new ArrayList<>();
            for (String pedido : pedidos) {
                PlanoDownload.Item item = porId.get(pedido);
                itens.add(item == null
                        ? new ItemBaixado(pedido, null, null, FALHOU, "não encontrado no curso")
                        : executarItem(item));
            }
            int baixados = (int) itens.stream().filter(i -> BAIXADO.equals(i.status())).count();
            int pulados = (int) itens.stream().filter(i -> PULADO.equals(i.status())).count();
            return new ResultadoSelecao(pastaCurso.toString(), baixados, pulados,
                    itens.size() - baixados - pulados, itens);
        });
    }

    /** Pasta do curso: {@code <destino ou padrão>\<shortname sanitizado>}. */
    private Path pastaCurso(long id, String destino) {
        JsonNode cursos = moodle.chamar("core_course_get_courses_by_field", Map.of("field", "id", "value", id))
                .path("courses");
        if (cursos.isEmpty()) {
            throw new MoodleException("Curso " + id + " não encontrado.");
        }
        Path base = destino != null && !destino.isBlank() ? Path.of(destino) : pastaPadrao();
        return base.resolve(NomesArquivo.sanitizar(cursos.get(0).path("shortname").asText(), NomesArquivo.MAX_CURSO))
                .toAbsolutePath().normalize();
    }

    private ItemBaixado executarItem(PlanoDownload.Item item) {
        String caminho = item.alvo().toString();
        if (!item.valido()) {
            return new ItemBaixado(item.id(), item.nomeOriginal(), null, FALHOU, item.nomeOriginal() + " (nome inválido)");
        }
        if (mesmoTamanho(item.alvo(), item.filesize())) {
            return new ItemBaixado(item.id(), item.nomeOriginal(), caminho, PULADO, null);
        }
        try {
            moodle.baixar(item.fileurl(), item.alvo(), item.nomeOriginal());
            return new ItemBaixado(item.id(), item.nomeOriginal(), caminho, BAIXADO, null);
        } catch (MoodleException e) {
            return new ItemBaixado(item.id(), item.nomeOriginal(), caminho, FALHOU, e.getMessage());
        }
    }

    private Path pastaPadrao() {
        return downloadDir.filter(d -> !d.isBlank()).map(Path::of)
                .orElseGet(() -> TokenStore.homePadrao().resolve("Documents").resolve("Moodle"));
    }

    private static boolean mesmoTamanho(Path alvo, long tamanho) {
        try {
            return tamanho >= 0 && Files.isRegularFile(alvo) && Files.size(alvo) == tamanho;
        } catch (IOException e) {
            return false;
        }
    }

    private long meuId() {
        String token = tokenStore.resolver();
        Long id = userIds.get(token);
        if (id == null) {
            id = moodle.chamar("core_webservice_get_site_info", Map.of()).path("userid").asLong();
            userIds.put(token, id);
        }
        return id;
    }

    private static long validarCurso(Long cursoId) {
        if (cursoId == null || cursoId <= 0) {
            throw new ToolCallException("Parâmetro 'cursoId' obrigatório (inteiro positivo; veja listar_cursos).");
        }
        return cursoId;
    }

    private static String texto(JsonNode n, String campo) {
        JsonNode v = n.get(campo);
        return v == null || v.isNull() ? "" : v.asText("");
    }

    /** Converte erros de domínio em resultado de erro da tool, sem stack trace. */
    private static <T> T executar(Supplier<T> acao) {
        try {
            return acao.get();
        } catch (MoodleException e) {
            throw new ToolCallException(e.getMessage());
        }
    }
}
