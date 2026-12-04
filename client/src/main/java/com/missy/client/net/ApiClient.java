package com.missy.client.net;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Pure HTTP/JSON client talking to the Javalin backend (zero JDBC / SQL).
 */
public class ApiClient {

    public static class ApiClientException extends RuntimeException {
        private final int statusCode;

        public ApiClientException(int statusCode, String message) {
            super(message);
            this.statusCode = statusCode;
        }

        public int getStatusCode() {
            return statusCode;
        }
    }

    private final String baseUrl;
    private final HttpClient httpClient;
    private final ObjectMapper mapper;
    private volatile String authToken;

    public ApiClient(String baseUrl) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .build();
        this.mapper = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    }

    public void setToken(String token) {
        this.authToken = token;
    }

    public void clearToken() {
        this.authToken = null;
    }

    public String getToken() {
        return authToken;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public <T> T get(String path, Class<T> responseType) {
        return send("GET", path, null, responseType, null);
    }

    public <T> T get(String path, TypeReference<T> typeRef) {
        return send("GET", path, null, null, typeRef);
    }

    public <T> T post(String path, Object body, Class<T> responseType) {
        return send("POST", path, body, responseType, null);
    }

    public <T> T put(String path, Object body, Class<T> responseType) {
        return send("PUT", path, body, responseType, null);
    }

    public <T> T patch(String path, Object body, Class<T> responseType) {
        return send("PATCH", path, body, responseType, null);
    }

    public void delete(String path) {
        send("DELETE", path, null, Void.class, null);
    }

    private <T> T send(
        String method,
        String path,
        Object body,
        Class<T> responseClass,
        TypeReference<T> typeRef
    ) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(60));

            String token = this.authToken;
            if (token != null && !token.isBlank()) {
                builder.header("Authorization", "Bearer " + token);
            }

            if (body != null) {
                String json = mapper.writeValueAsString(body);
                builder.header("Content-Type", "application/json");
                builder.method(method, HttpRequest.BodyPublishers.ofString(json));
            } else {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            }

            HttpResponse<String> response = httpClient.send(
                builder.build(),
                HttpResponse.BodyHandlers.ofString()
            );

            int status = response.statusCode();
            String respBody = response.body();

            if (status < 200 || status >= 300) {
                throw new ApiClientException(status, extractErrorMessage(status, respBody));
            }

            if (responseClass == Void.class || respBody == null || respBody.isBlank()) {
                return null;
            }
            if (typeRef != null) {
                return mapper.readValue(respBody, typeRef);
            }
            return mapper.readValue(respBody, responseClass);
        } catch (ApiClientException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ApiClientException(0, "Request interrupted");
        } catch (IOException e) {
            throw new ApiClientException(
                0,
                "Cannot reach MISSY server at " + baseUrl + ". If the cloud server was sleeping, wait ~30 seconds and try again."
            );
        }
    }

    private String extractErrorMessage(int status, String body) {
        if (body != null && !body.isBlank()) {
            try {
                JsonNode node = mapper.readTree(body);
                if (node.has("error")) {
                    return "HTTP " + status + ": " + node.get("error").asText();
                }
            } catch (IOException ignored) {
            }
        }
        return "HTTP " + status + " error";
    }
}
