public final class PaymentRiskPolicyTest {
    public static void main(String[] args) {
        PaymentNotificationService.RiskPolicy policy = new PaymentNotificationService.RiskPolicy(70);

        var routine = new PaymentNotificationService.PaymentEvent(
                "evt-100", "pay-100", "customer@example.com", 12500, "USD", 69);
        var elevated = new PaymentNotificationService.PaymentEvent(
                "evt-101", "pay-101", "customer@example.com", 12500, "USD", 70);

        assertEquals(PaymentNotificationService.RiskDecision.SEND_CUSTOMER_NOTICE, policy.decide(routine));
        assertEquals(PaymentNotificationService.RiskDecision.MANUAL_REVIEW, policy.decide(elevated));
        System.out.println("PaymentRiskPolicyTest passed");
    }

    private static void assertEquals(Object expected, Object actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected " + expected + " but got " + actual);
        }
    }
}
