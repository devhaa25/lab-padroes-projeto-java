package one.digitalinnovation.gof.singleton;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class singletonHeitor {
    //record cria uma classe que só guarda dados
    record Tarefa(int id, String titulo) {
        String toJson() {
            return "{\"id\":" + id + ",\"titulo\":\"" + formatar_json(titulo) + "\"}";
        }
        //formata o json usando delimitadores ou aspas duplas ou contra barra
        private static String formatar_json(String s) {
            StringBuilder sb = new StringBuilder();
            for (char c : s.toCharArray()) {
                if (c == '"' || c == '\\') sb.append('\\').append(c);
                else if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                else sb.append(c);
            }
            return sb.toString();
        }
    }

    // O singleton
    static final class TarefaSingleton {
        private final Map<Integer, Tarefa> tarefas = new ConcurrentSkipListMap<>();
        private final AtomicInteger proximoId = new AtomicInteger(1);

        private TarefaSingleton() {}                 // ninguém de fora dá "new"

        private static class Holder {                 // criado só no primeiro uso, thread-safe
            private static final TarefaSingleton INSTANCIA = new TarefaSingleton();
        }

        static TarefaSingleton getInstance() {
            return Holder.INSTANCIA;
        }

        Tarefa criar(String titulo) {
            int id = proximoId.getAndIncrement();
            Tarefa t = new Tarefa(id, titulo);
            tarefas.put(id, t);
            return t;
        }

        Tarefa buscar(int id) { return tarefas.get(id); }

        Tarefa atualizar(int id, String titulo) {
            //usar _ para avisar que nao vai ser usado ainda mesmo
            return tarefas.computeIfPresent(id, (k, _) -> new Tarefa(k, titulo));
        }

        boolean remover(int id) { return tarefas.remove(id) != null; }

        String listarJson() {
            return tarefas.values().stream().map(Tarefa::toJson)
                    .collect(Collectors.joining(",", "[", "]"));
        }
    }

    //o http
    private static final Pattern ROTA = Pattern.compile("^/tarefas(?:/(\\d{1,9}))?/?$");
    private static final Pattern TITULO =
            Pattern.compile("\"titulo\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");

    static void main() throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(8080), 0);
        server.createContext("/tarefas", singletonHeitor::tratar);
        server.start();
        System.out.println("API em http://localhost:8080/tarefas");
    }

    private static void tratar(HttpExchange ex) throws IOException {
        try (ex) {
            Matcher rota = ROTA.matcher(ex.getRequestURI().getPath());
            if (!rota.matches()) {
                erro(ex, 404, "Rota não encontrada");
                return;
            }
            TarefaSingleton repo = TarefaSingleton.getInstance();
            Integer id = rota.group(1) == null ? null : Integer.valueOf(rota.group(1));
            String metodo = ex.getRequestMethod();

            if (id == null) {
                switch (metodo) {
                    case "GET" -> responder(ex, 200, repo.listarJson());
                    case "POST" -> {
                        String titulo = lerTitulo(ex);
                        if (titulo == null) erro(ex, 400, "Informe o titulo");
                        else responder(ex, 201, repo.criar(titulo).toJson());
                    }
                    default -> erro(ex, 405, "Método não permitido");
                }
                return;
            }

            switch (metodo) {
                case "GET" -> encontrada(ex, repo.buscar(id));
                case "PUT" -> {
                    String titulo = lerTitulo(ex);
                    if (titulo == null) erro(ex, 400, "Informe o titulo");
                    else encontrada(ex, repo.atualizar(id, titulo));
                }
                case "DELETE" -> {
                    if (repo.remover(id)) ex.sendResponseHeaders(204, -1);
                    else erro(ex, 404, "Tarefa não encontrada");
                }
                default -> erro(ex, 405, "Método não permitido");
            }
        }
    }

    private static String lerTitulo(HttpExchange ex) throws IOException {
        String corpo = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        Matcher m = TITULO.matcher(corpo);
        if (!m.find()) return null;
        String titulo = m.group(1).replaceAll("\\\\([\"\\\\/])", "$1");
        return titulo.isBlank() ? null : titulo;
    }

    private static void encontrada(HttpExchange ex, Tarefa t) throws IOException {
        if (t == null) erro(ex, 404, "Tarefa não encontrada");
        else responder(ex, 200, t.toJson());
    }

    private static void erro(HttpExchange ex, int status, String msg) throws IOException {
        responder(ex, status, "{\"erro\":\"" + msg + "\"}");
    }

    private static void responder(HttpExchange ex, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
