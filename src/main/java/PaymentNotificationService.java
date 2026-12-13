import java.io.IOException;

public final class PaymentNotificationService {
    private final InfraiClient infrai;
    private final RiskPolicy riskPolicy;

    public PaymentNotificationService(InfraiClient infrai, RiskPolicy riskPolicy) {
        this.infrai = infrai;
        this.riskPolicy = riskPolicy;
    }

    public NotificationResult handle(PaymentEvent event) throws IOException, InterruptedException {
        RiskDecision decision = riskPolicy.decide(event);
        if (decision == RiskDecision.MANUAL_REVIEW) {
            return new NotificationResult(event.eventId(), decision, null);
        }
        String subject = "Payment " + event.paymentId() + " received";
        String text = "Payment reference: " + event.paymentId() + "\n"
                + "Event reference: " + event.eventId() + "\n"
                + "Amount: " + event.amountMinor() + " " + event.currency() + "\n"
                + "Decision: " + decision;
        InfraiClient.Envelope reply = infrai.sendEmail(event.customerEmail(), subject, text,
                "payment-notification:" + event.eventId());
        return new NotificationResult(event.eventId(), decision,
                InfraiClient.stringField(reply.rawJson(), "message_id"));
    }

    public record PaymentEvent(String eventId, String paymentId, String customerEmail,
                               long amountMinor, String currency, int riskScore) {
        public PaymentEvent {
            if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId is required");
            if (paymentId == null || paymentId.isBlank()) throw new IllegalArgumentException("paymentId is required");
            if (amountMinor <= 0) throw new IllegalArgumentException("amountMinor must be positive");
            if (riskScore < 0 || riskScore > 100) throw new IllegalArgumentException("riskScore must be 0..100");
        }
    }

    public record NotificationResult(String eventId, RiskDecision decision, String messageId) {}

    public enum RiskDecision { SEND_CUSTOMER_NOTICE, MANUAL_REVIEW }

    public static final class RiskPolicy {
        private final int manualReviewThreshold;

        public RiskPolicy(int manualReviewThreshold) {
            this.manualReviewThreshold = manualReviewThreshold;
        }

        public RiskDecision decide(PaymentEvent event) {
            return event.riskScore() >= manualReviewThreshold
                    ? RiskDecision.MANUAL_REVIEW
                    : RiskDecision.SEND_CUSTOMER_NOTICE;
        }
    }
}
