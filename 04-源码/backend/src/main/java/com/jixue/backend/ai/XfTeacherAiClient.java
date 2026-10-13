package com.jixue.backend.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Sinks;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicBoolean;

@Component
public class XfTeacherAiClient {

    private static final Logger log = LoggerFactory.getLogger(XfTeacherAiClient.class);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(65);
    private static final String PROVIDER = "xfyun-maas";

    private final ObjectMapper om;
    private final HttpClient httpClient;
    private final String wsUrl;
    private final String appId;
    private final String apiKey;
    private final String apiSecret;
    private final String domain;
    private final String patchId;

    public XfTeacherAiClient(ObjectMapper om) {
        this.om = om;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build();
        this.wsUrl = AiDefaults.TEACHER_WS_URL;
        this.appId = AiDefaults.TEACHER_APP_ID;
        this.apiKey = AiDefaults.TEACHER_API_KEY;
        this.apiSecret = AiDefaults.TEACHER_API_SECRET;
        this.domain = AiDefaults.TEACHER_DOMAIN;
        this.patchId = AiDefaults.TEACHER_PATCH_ID;
    }

    public boolean isConfigured() {
        return isNonBlank(wsUrl)
                && isNonBlank(appId)
                && isNonBlank(apiKey)
                && isNonBlank(apiSecret)
                && isNonBlank(domain);
    }

    public String provider() {
        return PROVIDER;
    }

    public String model() {
        return domain;
    }

    public Flux<String> streamText(String systemPrompt, String userPrompt, boolean strictJson) {
        if (!isConfigured()) {
            return Flux.error(new IllegalStateException("Teacher AI WebSocket client is not configured"));
        }

        Sinks.Many<String> sink = Sinks.many().unicast().onBackpressureBuffer();
        AtomicBoolean done = new AtomicBoolean(false);

        final String requestJson;
        final URI authUri;
        try {
            requestJson = buildRequestJson(systemPrompt, userPrompt, strictJson);
            authUri = buildAuthenticatedUri();
        } catch (Exception e) {
            return Flux.error(e);
        }

        httpClient.newWebSocketBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .buildAsync(authUri, new WebSocket.Listener() {
                    private final StringBuilder frame = new StringBuilder();

                    @Override
                    public void onOpen(WebSocket webSocket) {
                        webSocket.sendText(requestJson, true)
                                .whenComplete((ignored, err) -> {
                                    if (err != null) {
                                        emitError(done, sink, err);
                                        closeQuietly(webSocket);
                                        return;
                                    }
                                    webSocket.request(1);
                                });
                    }

                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        frame.append(data);
                        if (!last) {
                            webSocket.request(1);
                            return CompletableFuture.completedFuture(null);
                        }

                        String message = frame.toString();
                        frame.setLength(0);

                        try {
                            JsonNode root = om.readTree(message);
                            JsonNode header = root.path("header");
                            int code = header.path("code").asInt(0);
                            if (code != 0) {
                                String upstreamMessage = header.path("message").asText("teacher ai upstream fail");
                                emitError(done, sink, new IllegalStateException(upstreamMessage));
                                closeQuietly(webSocket);
                                return CompletableFuture.completedFuture(null);
                            }

                            JsonNode textArray = root.path("payload").path("choices").path("text");
                            if (textArray.isArray()) {
                                for (JsonNode chunk : textArray) {
                                    String content = chunk.path("content").asText("");
                                    if (!content.isEmpty()) {
                                        sink.tryEmitNext(content);
                                    }
                                }
                            }

                            if (header.path("status").asInt(0) == 2) {
                                emitComplete(done, sink);
                                closeQuietly(webSocket);
                            } else {
                                webSocket.request(1);
                            }
                        } catch (Exception e) {
                            emitError(done, sink, e);
                            closeQuietly(webSocket);
                        }
                        return CompletableFuture.completedFuture(null);
                    }

                    @Override
                    public void onError(WebSocket webSocket, Throwable error) {
                        emitError(done, sink, error);
                    }

                    @Override
                    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
                        if (!done.get()) {
                            if (statusCode >= 4000) {
                                emitError(done, sink, new IllegalStateException(reason));
                            } else {
                                emitComplete(done, sink);
                            }
                        }
                        return CompletableFuture.completedFuture(null);
                    }
                })
                .whenComplete((ignored, err) -> {
                    if (err != null) {
                        emitError(done, sink, err);
                    }
                });

        return sink.asFlux().timeout(REQUEST_TIMEOUT);
    }

    public String generateText(String systemPrompt, String userPrompt, boolean strictJson) {
        return streamText(systemPrompt, userPrompt, strictJson)
                .collectList()
                .map(parts -> String.join("", parts))
                .block(REQUEST_TIMEOUT);
    }

    private URI buildAuthenticatedUri() throws Exception {
        URI httpUri = URI.create(wsUrl.replace("wss://", "https://").replace("ws://", "http://"));
        String date = DateTimeFormatter.RFC_1123_DATE_TIME.format(ZonedDateTime.now(ZoneOffset.UTC));
        String signatureOrigin = "host: " + httpUri.getHost() + "\n"
                + "date: " + date + "\n"
                + "GET " + httpUri.getPath() + " HTTP/1.1";

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(apiSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signature = Base64.getEncoder().encodeToString(
                mac.doFinal(signatureOrigin.getBytes(StandardCharsets.UTF_8))
        );
        String authorizationOrigin = "api_key=\"" + apiKey
                + "\", algorithm=\"hmac-sha256\", headers=\"host date request-line\", signature=\""
                + signature + "\"";
        String authorization = Base64.getEncoder().encodeToString(
                authorizationOrigin.getBytes(StandardCharsets.UTF_8)
        );

        String query = "authorization=" + urlEncode(authorization)
                + "&date=" + urlEncode(date)
                + "&host=" + urlEncode(httpUri.getHost());
        return URI.create(wsUrl + "?" + query);
    }

    private String buildRequestJson(String systemPrompt, String userPrompt, boolean strictJson) throws Exception {
        ObjectNode root = om.createObjectNode();
        ObjectNode header = root.putObject("header");
        header.put("app_id", appId);
        header.put("uid", "teacher-" + UUID.randomUUID().toString().substring(0, 8));
        if (isNonBlank(patchId)) {
            ArrayNode patchIds = header.putArray("patch_id");
            patchIds.add(patchId);
        }

        ObjectNode chat = root.putObject("parameter").putObject("chat");
        chat.put("domain", domain);
        chat.put("temperature", strictJson ? 0.1D : 0.4D);
        chat.put("max_tokens", strictJson ? 1024 : 2048);
        if (strictJson) {
            chat.putObject("response_format").put("type", "json_object");
        }

        ArrayNode text = root.putObject("payload")
                .putObject("message")
                .putArray("text");
        text.addObject()
                .put("role", "system")
                .put("content", systemPrompt);
        text.addObject()
                .put("role", "user")
                .put("content", userPrompt);
        return om.writeValueAsString(root);
    }

    private void emitError(AtomicBoolean done, Sinks.Many<String> sink, Throwable error) {
        if (done.compareAndSet(false, true)) {
            sink.tryEmitError(error);
        } else {
            log.debug("teacher ai error after terminal signal: {}", error.getMessage());
        }
    }

    private void emitComplete(AtomicBoolean done, Sinks.Many<String> sink) {
        if (done.compareAndSet(false, true)) {
            sink.tryEmitComplete();
        }
    }

    private void closeQuietly(WebSocket webSocket) {
        try {
            webSocket.sendClose(WebSocket.NORMAL_CLOSURE, "done");
        } catch (Exception e) {
            log.debug("teacher ai websocket close ignored: {}", e.getMessage());
        }
    }

    private String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }
}
