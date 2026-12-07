/*
 * Copyright (C) 2025-2026 LoadUp Cloud
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.loadup.modules.gotone.app.integration;

import io.github.loadup.modules.gotone.client.Gotone.Account;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** HTTP client used by Gotone delivery providers. */
public final class GotoneHttp implements AutoCloseable {
    private static final int MAX_POOLED_CLIENTS = 32;
    private static final long MAX_RESPONSE_BYTES = 1024L * 1024L;
    private final Map<Integer, HttpClient> pooledClients = new HashMap<>();
    private boolean closed;

    public static String form(Map<String, String> fields) {
        return fields.entrySet().stream()
                .map(entry -> encode(entry.getKey()) + "=" + encode(entry.getValue()))
                .collect(Collectors.joining("&"));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    public static HttpRequest.Builder post(
            URI uri, Account account, String contentType, String body, String deliveryId) {
        var builder = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(account.requestTimeoutMs()))
                .header("Content-Type", contentType)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (deliveryId != null) {
            builder.header("Idempotency-Key", deliveryId);
        }
        return builder;
    }

    public HttpResponse<String> send(Account account, HttpRequest request) throws IOException, InterruptedException {
        return send(
                account,
                request,
                info -> HttpResponse.BodySubscribers.limiting(
                        HttpResponse.BodyHandlers.ofString().apply(info), MAX_RESPONSE_BYTES));
    }

    public <T> HttpResponse<T> send(Account account, HttpRequest request, HttpResponse.BodyHandler<T> bodyHandler)
            throws IOException, InterruptedException {
        int timeout = account.connectTimeoutMs();
        HttpClient pooled = pooledClient(timeout);
        // The delivery handler enforces the total deadline, including response-body reads.
        if (pooled != null) {
            return pooled.send(request, bodyHandler);
        }
        HttpClient temporary = newClient(timeout);
        try {
            return temporary.send(request, bodyHandler);
        } finally {
            temporary.shutdown();
        }
    }

    private synchronized HttpClient pooledClient(int timeout) throws IOException {
        if (closed) {
            throw new IOException("Gotone HTTP transport is closed");
        }
        if (pooledClients.size() >= MAX_POOLED_CLIENTS && !pooledClients.containsKey(timeout)) {
            return null;
        }
        return pooledClients.computeIfAbsent(timeout, GotoneHttp::newClient);
    }

    private static HttpClient newClient(int timeout) {
        return HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(timeout))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public synchronized void close() {
        closed = true;
        pooledClients.values().forEach(HttpClient::shutdown);
        pooledClients.clear();
    }

    public GotoneProvider.Outcome sendJson(
            Account account, HttpRequest request, JsonMapper json, Function<JsonNode, GotoneProvider.Outcome> outcome) {
        try {
            var response = send(account, request);
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                return failure(response.statusCode());
            }
            return outcome.apply(json.readTree(response.body()));
        } catch (HttpConnectTimeoutException exception) {
            return GotoneProvider.Outcome.retry("CONNECT_TIMEOUT");
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return GotoneProvider.Outcome.unknown("INTERRUPTED");
        } catch (IOException | RuntimeException exception) {
            return GotoneProvider.Outcome.unknown("NO_PROVIDER_RESULT");
        }
    }

    public static GotoneProvider.Outcome failure(int status) {
        if (status == 429 || status == 401 || status == 403) {
            return GotoneProvider.Outcome.retry("HTTP_" + status);
        }
        if (status == 408 || status >= 500) {
            return GotoneProvider.Outcome.unknown("HTTP_" + status);
        }
        return GotoneProvider.Outcome.failed("HTTP_" + status);
    }
}
