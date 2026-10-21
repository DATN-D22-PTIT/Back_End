package com.weather.simulation.support;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * service1 / service2 giả cho test: POST /internal/jobs/{sourceCode}/run -> 202 {sourceCode, started: true} với nguồn trong
 * {@link #sources}, nguồn khác -> 404 job.source.unknown; {@link #fail} -> 500. Ghi lại header Authorization và nguồn gần nhất.
 */
public final class JobServiceStub {

    private static final String PREFIX = "/internal/jobs/";

    private final HttpServer server;
    private final Set<String> sources;
    public volatile String lastAuthorization;
    public volatile String lastSource;
    public volatile boolean fail = false;

    private JobServiceStub(HttpServer server, Set<String> sources) {
        this.server = server;
        this.sources = sources;
    }

    public static JobServiceStub start(Set<String> sources) {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            JobServiceStub stub = new JobServiceStub(server, sources);
            server.createContext("/internal/jobs", stub::handle);
            server.start();
            return stub;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    public void reset() {
        lastAuthorization = null;
        lastSource = null;
        fail = false;
    }

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        lastAuthorization = ex.getRequestHeaders().getFirst("Authorization");
        if (fail) {
            send(ex, 500, "{\"success\":false,\"code\":\"error.internal\"}");
            return;
        }
        if (!"POST".equals(ex.getRequestMethod()) || !path.startsWith(PREFIX) || !path.endsWith("/run")) {
            send(ex, 404, "{\"success\":false,\"code\":\"error.notFound\"}");
            return;
        }
        String code = path.substring(PREFIX.length(), path.length() - "/run".length());
        lastSource = code;
        if (!sources.contains(code)) {
            send(ex, 404, "{\"success\":false,\"code\":\"job.source.unknown\"}");
            return;
        }
        send(ex, 202, "{\"success\":true,\"data\":{\"sourceCode\":\"" + code + "\",\"started\":true}}");
    }

    private static void send(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = ex.getResponseBody()) {
            out.write(bytes);
        }
    }
}
