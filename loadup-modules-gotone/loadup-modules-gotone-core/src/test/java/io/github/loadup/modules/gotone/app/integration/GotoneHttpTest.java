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

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.loadup.modules.gotone.app.integration.GotoneProvider.Outcome;
import io.github.loadup.modules.gotone.client.Gotone.Account;
import io.github.loadup.modules.gotone.client.Gotone.Channel;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class GotoneHttpTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void classifiesRealLoopbackResponsesAndTransportInterruptions() throws Exception {
        AtomicInteger redirectTargetCalls = new AtomicInteger();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            server.setExecutor(executor);
            server.createContext("/ok", exchange -> respond(exchange, 200, "{\"ok\":true}"));
            server.createContext("/redirect-target", exchange -> {
                redirectTargetCalls.incrementAndGet();
                respond(exchange, 200, "{\"ok\":true}");
            });
            server.createContext("/redirect", exchange -> {
                exchange.getResponseHeaders().add("Location", "/redirect-target");
                respond(exchange, 302, "");
            });
            server.createContext("/retry", exchange -> respond(exchange, 429, ""));
            server.createContext("/unknown", exchange -> respond(exchange, 503, ""));
            server.createContext("/failed", exchange -> respond(exchange, 400, ""));
            server.createContext("/disconnect", exchange -> exchange.close());
            server.createContext("/slow", exchange -> {
                try {
                    Thread.sleep(500);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                }
                exchange.close();
            });
            server.createContext("/oversize", exchange -> {
                byte[] body = new byte[1024 * 1024 + 1024];
                Arrays.fill(body, (byte) 'x');
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            server.start();
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            try (var http = new GotoneHttp()) {
                Account account = account(200);
                assertThat(sendJson(http, account, base + "/ok")).isEqualTo(Outcome.sent("true"));
                assertThat(sendJson(http, account, base + "/retry")).isEqualTo(Outcome.retry("HTTP_429"));
                assertThat(sendJson(http, account, base + "/unknown")).isEqualTo(Outcome.unknown("HTTP_503"));
                assertThat(sendJson(http, account, base + "/failed")).isEqualTo(Outcome.failed("HTTP_400"));
                assertThat(sendJson(http, account, base + "/redirect")).isEqualTo(Outcome.failed("HTTP_302"));
                assertThat(redirectTargetCalls).hasValue(0);
                assertThat(sendJson(http, account, base + "/disconnect"))
                        .isEqualTo(Outcome.unknown("NO_PROVIDER_RESULT"));
                assertThat(sendJson(http, account, base + "/slow")).isEqualTo(Outcome.unknown("NO_PROVIDER_RESULT"));
                assertThat(sendJson(http, account, base + "/oversize"))
                        .isEqualTo(Outcome.unknown("NO_PROVIDER_RESULT"));
                assertThat(sendJson(http, account, "http://127.0.0.1:" + closedPort() + "/closed"))
                        .isEqualTo(Outcome.unknown("NO_PROVIDER_RESULT"));
            }
        } finally {
            server.stop(0);
        }
    }

    private static Account account(int requestTimeoutMs) {
        return new Account(
                "fixture",
                Channel.SMS,
                "fixture",
                true,
                1,
                "env:GOTONE_SECRET_TEST",
                500,
                requestTimeoutMs,
                0,
                Map.of());
    }

    private static Outcome sendJson(GotoneHttp http, Account account, String url) {
        var request = GotoneHttp.post(URI.create(url), account, "application/json", "{}", "delivery-1")
                .build();
        return http.sendJson(
                account,
                request,
                JSON,
                node -> Outcome.sent(Boolean.toString(node.get("ok").asBoolean())));
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) {
            exchange.getResponseBody().write(bytes);
        }
        exchange.close();
    }

    private static int closedPort() throws IOException {
        try (var socket = new ServerSocket(0, 0, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }
}
