import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.BindException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A small web server using Java's built-in com.sun.net.httpserver (part of the JDK, not a library).
 *
 *   GET    /                         -> the web page (index.html)
 *   GET    /api/tasks?status=done    -> list tasks as JSON (status is optional)
 *   POST   /api/tasks                -> add      body: {"description": "..."}
 *   PUT    /api/tasks/{id}           -> update   body: {"description": "..."} and/or {"status": "done"}
 *   DELETE /api/tasks/{id}           -> delete
 *
 * It uses the same TaskStore as the CLI, so both read and write the same tasks.json.
 */
public class TaskWebServer {
    private static final int MAX_BODY_BYTES = 10_000;

    public static void start(TaskStore store, int port) throws IOException {
        store.load(); // check the file is readable before starting (and create it if missing)

        HttpServer server;
        try {
            // 127.0.0.1 = only reachable from this computer, not from the network
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
        } catch (BindException e) {
            int altPort = port < 65535 ? port + 1 : port - 1;
            throw new TaskException("Port " + port + " is already in use. Try: java TaskCli serve " + altPort);
        }
        server.createContext("/", exchange -> handlePage(exchange, store));
        server.createContext("/api/tasks", exchange -> handleApi(exchange, store));
        server.start();

        System.out.println("Task Tracker web page running at http://localhost:" + port);
        System.out.println("Using " + store.getFile().toAbsolutePath());
        System.out.println("Press Ctrl+C to stop.");
    }

    // ---------------------------------------------------------------- web page

    private static void handlePage(HttpExchange ex, TaskStore store) throws IOException {
        if (!"GET".equals(ex.getRequestMethod())) {
            send(ex, 405, "text/plain", "Method not allowed");
            return;
        }
        String path = ex.getRequestURI().getPath();
        if (!path.equals("/") && !path.equals("/index.html")) {
            send(ex, 404, "text/plain", "Not found");
            return;
        }
        byte[] html = loadIndexHtml(store);
        if (html == null) {
            send(ex, 500, "text/plain", "index.html not found. Put it in the same folder as the .class files or working directory.");
            return;
        }
        send(ex, 200, "text/html; charset=utf-8", new String(html, StandardCharsets.UTF_8));
    }

    private static byte[] loadIndexHtml(TaskStore store) throws IOException {
        // Prefer index.html next to the .class files (the classpath)
        try (InputStream in = TaskWebServer.class.getResourceAsStream("/index.html")) {
            if (in != null) {
                return readAllBytes(in, Integer.MAX_VALUE);
            }
        }
        // Fallback for IDEs that put .class files in a separate output folder (e.g. bin/ or out/)
        Path cwdHtml = Paths.get("index.html");
        if (Files.isRegularFile(cwdHtml)) {
            return Files.readAllBytes(cwdHtml);
        }
        Path storeDirHtml = store.getFile().toAbsolutePath().resolveSibling("index.html");
        if (Files.isRegularFile(storeDirHtml)) {
            return Files.readAllBytes(storeDirHtml);
        }
        return null;
    }

    // ---------------------------------------------------------------- JSON API

    private static void handleApi(HttpExchange ex, TaskStore store) throws IOException {
        try {
            String method = ex.getRequestMethod();
            String rest = ex.getRequestURI().getPath().substring("/api/tasks".length()); // "" or "/5"
            if (!rest.isEmpty() && !rest.startsWith("/")) {
                throw new TaskException("Not found", 404);
            }
            Integer id = parsePathId(rest);

            // Changes must be sent as JSON. Browsers block other websites from doing that
            // to localhost, which protects your tasks from random pages you visit.
            if (!method.equals("GET")) {
                String type = ex.getRequestHeaders().getFirst("Content-Type");
                boolean isJson = type != null && type.toLowerCase(Locale.ROOT).startsWith("application/json");
                if (!method.equals("DELETE") && !isJson) {
                    throw new TaskException("Content-Type must be application/json");
                }
                if (method.equals("DELETE") && !"XMLHttpRequest".equals(ex.getRequestHeaders().getFirst("X-Requested-With"))) {
                    throw new TaskException("Missing X-Requested-With header", 403);
                }
            }

            if (id == null && method.equals("GET")) {
                String status = queryParam(ex, "status");
                sendJson(ex, 200, toJsonArray(store.list(status)));

            } else if (id == null && method.equals("POST")) {
                Map<String, Object> body = readJsonBody(ex);
                Task t = store.add(stringField(body, "description"));
                sendJson(ex, 201, t.toJson());

            } else if (id != null && method.equals("PUT")) {
                Map<String, Object> body = readJsonBody(ex);
                boolean hasDescription = body.containsKey("description");
                boolean hasStatus = body.containsKey("status");
                if (!hasDescription && !hasStatus) {
                    throw new TaskException("Send \"description\" and/or \"status\" to update a task.");
                }
                String newDescription = hasDescription ? stringField(body, "description") : null;
                Status newStatus = hasStatus ? Status.fromLabel(stringField(body, "status")) : null;
                Task t = store.update(id, newDescription, newStatus);
                sendJson(ex, 200, t.toJson());

            } else if (id != null && method.equals("DELETE")) {
                Task t = store.delete(id);
                sendJson(ex, 200, t.toJson());

            } else {
                throw new TaskException("Method " + method + " not allowed here", 405);
            }
        } catch (TaskException e) {
            sendJson(ex, e.httpStatus(), "{\"error\": " + Json.quote(e.getMessage()) + "}");
        } catch (Exception e) {
            sendJson(ex, 500, "{\"error\": " + Json.quote("Server error: " + e.getMessage()) + "}");
        }
    }

    // ---------------------------------------------------------------- helpers

    private static Integer parsePathId(String rest) {
        if (rest.isEmpty() || rest.equals("/")) return null;
        String text = rest.startsWith("/") ? rest.substring(1) : rest;
        try {
            int id = Integer.parseInt(text);
            if (id <= 0) throw new NumberFormatException();
            return id;
        } catch (NumberFormatException e) {
            throw new TaskException("Invalid task ID '" + text + "'", 404);
        }
    }

    private static String queryParam(HttpExchange ex, String name) {
        String query = ex.getRequestURI().getRawQuery();
        if (query == null) return null;
        for (String pair : query.split("&")) {
            String[] kv = pair.split("=", 2);
            if (kv.length == 2 && kv[0].equals(name)) {
                try {
                    return URLDecoder.decode(kv[1], "UTF-8");
                } catch (IllegalArgumentException e) {
                    throw new TaskException("Invalid URL query parameter '" + name + "'");
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> readJsonBody(HttpExchange ex) throws IOException {
        byte[] bytes = readAllBytes(ex.getRequestBody(), MAX_BODY_BYTES + 1);
        if (bytes.length > MAX_BODY_BYTES) {
            throw new TaskException("Request body too large", 413);
        }
        Object parsed;
        try {
            parsed = Json.parse(new String(bytes, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new TaskException("Request body is not valid JSON: " + e.getMessage());
        }
        if (!(parsed instanceof Map)) {
            throw new TaskException("Request body must be a JSON object");
        }
        return (Map<String, Object>) parsed;
    }

    private static String stringField(Map<String, Object> body, String key) {
        Object value = body.get(key);
        if (!(value instanceof String)) {
            throw new TaskException("\"" + key + "\" must be a text value");
        }
        return (String) value;
    }

    private static String toJsonArray(List<Task> tasks) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < tasks.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(tasks.get(i).toJson());
        }
        return sb.append("]").toString();
    }

    private static byte[] readAllBytes(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int remaining = maxBytes;
        while (remaining > 0) {
            int read = in.read(buffer, 0, Math.min(buffer.length, remaining));
            if (read == -1) break;
            out.write(buffer, 0, read);
            remaining -= read;
        }
        return out.toByteArray();
    }

    private static void sendJson(HttpExchange ex, int code, String json) throws IOException {
        send(ex, code, "application/json; charset=utf-8", json);
    }

    private static void send(HttpExchange ex, int code, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", contentType);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
