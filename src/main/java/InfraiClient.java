import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class InfraiClient {
    private static final Pattern OK = Pattern.compile("\\\"ok\\\"\\s*:\\s*(true|false)");
    private static final Pattern ERROR = Pattern.compile("\\\"error\\\"\\s*:\\s*(\\{.*?})", Pattern.DOTALL);
    private static final Pattern CODE = Pattern.compile("\\\"code\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"");
    private static final Pattern MESSAGE = Pattern.compile("\\\"(?:message|hint)\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"");

    private final URI baseUrl;
    private final String apiKey;
    private final Duration timeout;
    private final HttpClient http;

    public InfraiClient(FintechConfiguration config) {
        this(config.baseUrl(), config.apiKey(), config.requestTimeout(),
                HttpClient.newBuilder().connectTimeout(config.requestTimeout()).build());
    }

    InfraiClient(URI baseUrl, String apiKey, Duration timeout, HttpClient http) {
        this.baseUrl = baseUrl;
        this.apiKey = apiKey;
        this.timeout = timeout;
        this.http = http;
    }

    // These methods form the code idiom: infrai.email.domain.verify and infrai.dns.record.upsert.
    public Envelope addDnsDomain(String domain, String operationId) throws IOException, InterruptedException {
        return request("POST", "/v1/dns/domain/add", json(Map.of("domain", domain)), operationId);
    }

    public Envelope upsertDnsRecord(String zoneId, String type, String name, String content,
                                    int ttl, String operationId) throws IOException, InterruptedException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("zone_id", zoneId);
        body.put("record_type", type);
        body.put("name", name);
        body.put("content", content);
        body.put("ttl", ttl);
        return request("PUT", "/v1/dns/record/upsert", json(body), operationId);
    }

    public Envelope verifyEmailDomain(String domain, String operationId) throws IOException, InterruptedException {
        return request("POST", "/v1/email/domain/verify", json(Map.of("domain", domain)), operationId);
    }

    public Envelope sendEmail(String to, String subject, String text, String operationId)
            throws IOException, InterruptedException {
        return request("POST", "/v1/email/send",
                json(Map.of("to", to, "subject", subject, "body", text)), operationId);
    }

    private Envelope request(String method, String path, String body, String operationId)
            throws IOException, InterruptedException {
        long delayMillis = 250;
        for (int attempt = 0; attempt < 4; attempt++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(baseUrl.resolve(path))
                    .timeout(timeout)
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Accept", "application/json");
            if (operationId != null) builder.header("Idempotency-Key", operationId);
            if (body == null) {
                builder.method(method, HttpRequest.BodyPublishers.noBody());
            } else {
                builder.header("Content-Type", "application/json")
                        .method(method, HttpRequest.BodyPublishers.ofString(body));
            }
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            Envelope envelope = decodeEnvelope(response.body(), response.statusCode());
            if (response.statusCode() == 429 && attempt < 3) {
                Thread.sleep(retryDelay(response, delayMillis));
                delayMillis *= 2;
                continue;
            }
            if (!envelope.ok()) throw new InfraiException(envelope.errorCode(), envelope.errorMessage(), response.statusCode());
            if (response.statusCode() >= 500) throw new IOException("Infrai transport response " + response.statusCode());
            return envelope;
        }
        throw new IOException("Retry budget exhausted");
    }

    static Envelope decodeEnvelope(String body, int statusCode) throws IOException {
        Matcher ok = OK.matcher(body);
        if (!ok.find()) throw new IOException("Invalid JSON envelope at HTTP " + statusCode);
        boolean accepted = Boolean.parseBoolean(ok.group(1));
        String errorCode = null;
        String errorMessage = null;
        if (!accepted) {
            Matcher error = ERROR.matcher(body);
            String errorJson = error.find() ? error.group(1) : "{}";
            errorCode = extract(errorJson, CODE);
            errorMessage = extract(errorJson, MESSAGE);
        }
        return new Envelope(accepted, body, errorCode, errorMessage);
    }

    private static long retryDelay(HttpResponse<?> response, long fallback) {
        return response.headers().firstValue("Retry-After").map(value -> {
            try { return Math.max(0, Long.parseLong(value) * 1000); }
            catch (NumberFormatException ignored) { return fallback; }
        }).orElse(fallback);
    }

    private static String extract(String input, Pattern pattern) {
        Matcher matcher = pattern.matcher(input);
        return matcher.find() ? matcher.group(1) : null;
    }

    static String stringField(String json, String field) {
        Pattern pattern = Pattern.compile("\\\"" + Pattern.quote(field) + "\\\"\\s*:\\s*\\\"([^\\\"]+)\\\"");
        String value = extract(json, pattern);
        if (value == null) throw new IllegalArgumentException("Missing field: " + field);
        return value;
    }

    static String json(Map<String, ?> values) {
        StringBuilder out = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, ?> entry : values.entrySet()) {
            if (!first) out.append(',');
            first = false;
            out.append('"').append(escape(entry.getKey())).append("\":");
            Object value = entry.getValue();
            if (value instanceof Number || value instanceof Boolean) out.append(value);
            else out.append('"').append(escape(String.valueOf(value))).append('"');
        }
        return out.append('}').toString();
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    public record Envelope(boolean ok, String rawJson, String errorCode, String errorMessage) {}

    public static final class InfraiException extends IOException {
        private final String code;
        private final int statusCode;

        InfraiException(String code, String message, int statusCode) {
            super(message == null ? "Request rejected" : message);
            this.code = code == null ? "REQUEST_REJECTED" : code;
            this.statusCode = statusCode;
        }

        public String code() { return code; }
        public int statusCode() { return statusCode; }
    }
}
