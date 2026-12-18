package com.voidkey.backend.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

/**
 * Thin HTTP client for integration tests: real requests through the real security
 * filter chain. Uses the JDK HttpClient (not TestRestTemplate) because the default
 * TestRestTemplate transport can't send PATCH, which the feedback endpoint uses.
 */
public class ApiClient {

    public record Response(int status, JsonNode body) {}

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private final String baseUrl;

    public ApiClient(int port) {
        this.baseUrl = "http://localhost:" + port;
    }

    public Response get(String path, String token) {
        return send(builder(path, token).GET());
    }

    public Response post(String path, String token, Object body) {
        return send(builder(path, token).POST(json(body)));
    }

    public Response delete(String path, String token) {
        return send(builder(path, token).DELETE());
    }

    public Response put(String path, String token, Object body) {
        return send(builder(path, token).PUT(json(body)));
    }

    public Response patch(String path, String token, Object body) {
        return send(builder(path, token).method("PATCH", json(body)));
    }

    // ---- scenario helpers -------------------------------------------------

    /** Signs up a fresh user and returns their JWT. */
    public String signupFreshUser() {
        String email = "it-" + UUID.randomUUID() + "@example.test";
        Response r = post("/api/auth/signup", null,
                Map.of("name", "IT User", "email", email, "password", "integration-pass"));
        expect(201, r);
        return r.body().get("token").asText();
    }

    public long createForm(String token, String title) {
        Response r = post("/api/forms", token, Map.of("title", title));
        expect(201, r);
        return r.body().get("id").asLong();
    }

    public long addQuestion(String token, long formId, String type, String label, boolean required) {
        Response r = post("/api/forms/" + formId + "/questions", token,
                Map.of("type", type, "label", label, "required", required));
        expect(201, r);
        return r.body().get("id").asLong();
    }

    public void publish(String token, long formId) {
        expect(200, patch("/api/forms/" + formId + "/publish", token, Map.of()));
    }

    public Response submit(long formId, Map<Long, String> answers) {
        return post("/api/forms/" + formId + "/submit", null, Map.of("answers", answers));
    }

    public static void expect(int status, Response r) {
        if (r.status() != status) {
            throw new AssertionError("Expected HTTP " + status + " but got " + r.status() + ": " + r.body());
        }
    }

    // ---- plumbing ---------------------------------------------------------

    private HttpRequest.Builder builder(String path, String token) {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .header("Content-Type", "application/json");
        if (token != null) {
            b.header("Authorization", "Bearer " + token);
        }
        return b;
    }

    private static HttpRequest.BodyPublisher json(Object body) {
        try {
            return HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private Response send(HttpRequest.Builder request) {
        try {
            HttpResponse<String> resp = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
            JsonNode body = resp.body() == null || resp.body().isBlank() ? null : JSON.readTree(resp.body());
            return new Response(resp.statusCode(), body);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
