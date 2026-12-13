import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Executors;

public final class FintechDomainApplication {
    public static void main(String[] args) throws Exception {
        FintechConfiguration config = FintechConfiguration.load(System.getenv(), args);
        InfraiClient client = new InfraiClient(config);
        DomainOnboardingService onboarding = new DomainOnboardingService(client, config);
        PaymentNotificationService notifications = new PaymentNotificationService(
                client, new PaymentNotificationService.RiskPolicy(70));

        HttpServer server = HttpServer.create(new InetSocketAddress(config.port()), 0);
        server.createContext("/operations/domain/onboard", exchange -> handleOnboarding(exchange, onboarding));
        server.createContext("/payments/notify", exchange -> handlePayment(exchange, notifications));
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        System.out.println("Fintech domain service listening on http://localhost:" + config.port());
    }

    private static void handleOnboarding(HttpExchange exchange, DomainOnboardingService service) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) { respond(exchange, 405, "{\"error\":\"method_not_allowed\"}"); return; }
        try {
            DomainOnboardingService.OnboardingResult result = service.onboard();
            respond(exchange, 200, InfraiClient.json(Map.of(
                    "domain", result.domain(), "zone_id", result.zoneId(),
                    "verification_status", result.verificationStatus(), "records_written", result.recordsWritten())));
        } catch (InfraiClient.InfraiException error) {
            respond(exchange, clientStatus(error.statusCode()), InfraiClient.json(Map.of("error", error.code())));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            respond(exchange, 503, "{\"error\":\"request_interrupted\"}");
        }
    }

    private static void handlePayment(HttpExchange exchange, PaymentNotificationService service) throws IOException {
        if (!"POST".equals(exchange.getRequestMethod())) { respond(exchange, 405, "{\"error\":\"method_not_allowed\"}"); return; }
        try {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            PaymentNotificationService.PaymentEvent event = new PaymentNotificationService.PaymentEvent(
                    InfraiClient.stringField(body, "event_id"), InfraiClient.stringField(body, "payment_id"),
                    InfraiClient.stringField(body, "customer_email"), longField(body, "amount_minor"),
                    InfraiClient.stringField(body, "currency"), (int) longField(body, "risk_score"));
            PaymentNotificationService.NotificationResult result = service.handle(event);
            Map<String, Object> response = new java.util.LinkedHashMap<>();
            response.put("event_id", result.eventId());
            response.put("decision", result.decision().name());
            if (result.messageId() != null) response.put("message_id", result.messageId());
            respond(exchange, 200, InfraiClient.json(response));
        } catch (IllegalArgumentException error) {
            respond(exchange, 400, InfraiClient.json(Map.of("error", error.getMessage())));
        } catch (InfraiClient.InfraiException error) {
            respond(exchange, clientStatus(error.statusCode()), InfraiClient.json(Map.of("error", error.code())));
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            respond(exchange, 503, "{\"error\":\"request_interrupted\"}");
        }
    }

    private static long longField(String json, String field) {
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\\\"" + java.util.regex.Pattern.quote(field) + "\\\"\\s*:\\s*(\\d+)").matcher(json);
        if (!matcher.find()) throw new IllegalArgumentException("Missing field: " + field);
        return Long.parseLong(matcher.group(1));
    }

    private static int clientStatus(int upstreamStatus) {
        return upstreamStatus >= 400 && upstreamStatus < 500 ? upstreamStatus : 502;
    }

    private static void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
