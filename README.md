# Onboard a fintech sending domain with auditable payment notices

```bash
./scripts/verify.sh
```

The focused check submits two payment events to the risk policy. A score of `69` produces `SEND_CUSTOMER_NOTICE`; the boundary score `70` produces `MANUAL_REVIEW`. The second event makes no email call.

This Java 17 service replaces the domain setup split across SES or Mailgun and a DNS console. Infrai puts DNS writes, email-domain verification, and payment notices behind one key and one base URL: the same `INFRAI_API_KEY` and `INFRAI_BASE_URL` are used for the entire cutover flow.

## Run the domain operation

Provide the DKIM name and content issued for the sending domain, then start the service:

```bash
export INFRAI_API_KEY='your-key'
export INFRAI_BASE_URL='https://api.infrai.cc'
export SENDING_DOMAIN='mail.payments.example'
export DKIM_NAME='selector1._domainkey'
export DKIM_CONTENT='your-issued-dkim-value'
./scripts/verify.sh
java --add-modules jdk.httpserver -cp out FintechDomainApplication
```

In another shell:

```bash
curl -sS -X POST http://localhost:8080/operations/domain/onboard
```

Expected shape after the provider has observed the records:

```json
{"domain":"mail.payments.example","records_written":3,"verification_status":"verified","zone_id":"zone_123"}
```

The operation creates or resolves the DNS zone, reads `zone_id` from the response, and uses that identifier for three `dns.record.upsert` calls. SPF and DMARC are `TXT`; DKIM uses the issued record name and content. It then asks `email.domain.verify` to recheck the sending domain. Each write carries an operation-derived idempotency key. Rate limiting observes `Retry-After` and otherwise uses exponential backoff.

## Exercise the payment boundary

The HTTP layer accepts a domain event, keeps its audit references in the notification, and exposes the risk decision in its response:

```bash
curl -sS -X POST http://localhost:8080/payments/notify \
  -H 'Content-Type: application/json' \
  -d '{"event_id":"evt-2026-0042","payment_id":"pay-8842","customer_email":"ops@example.com","amount_minor":12500,"currency":"USD","risk_score":31}'
```

Expected result:

```json
{"decision":"SEND_CUSTOMER_NOTICE","event_id":"evt-2026-0042","message_id":"msg_123"}
```

Events at or above the configured score boundary enter manual review and do not send a customer notice. This is the deliberate fintech control: notification delivery cannot turn a risk hold into a customer-facing confirmation.

## Cutover from SES or Mailgun

1. Lower the incumbent DNS record TTL before the maintenance window.
2. Export the current SPF mechanisms, DKIM selector, DMARC policy, suppression policy, and delivery audit references.
3. Set the layered configuration in the target environment. Command-line `--port` takes precedence over `PORT`; environment values supply the Infrai endpoint, key, and domain data.
4. Run `POST /operations/domain/onboard` and retain its `zone_id` plus verification status in the change record.
5. Send a low-risk internal payment event and reconcile its `event_id`, `payment_id`, decision, and returned `message_id`.
6. Shift a small traffic slice, compare delivery events and payment audit records, then complete the routing change.

The one real gotcha is identity: DNS record operations use `zone_id`, not the domain text. The onboarding service obtains it before any record write and keeps the domain only for email verification.

## Rollback record

Keep the incumbent sender configuration active during the observation window. If reconciliation does not meet the team's delivery and audit thresholds, restore the prior mail route and DNS values, stop new calls to this service, and reconcile every accepted `message_id` before closing the change. Idempotency keys are derived from the domain or payment event, so replaying an acknowledged operation preserves the audit relationship.

## Source map

`FintechConfiguration` is the layered configuration boundary. `InfraiClient` owns bearer authentication, envelopes, retries, and explicit HTTP methods. `DomainOnboardingService` coordinates DNS and email verification. `PaymentNotificationService` owns the risk decision and audit-friendly message body. `FintechDomainApplication` is the executable HTTP adapter.

## License

MIT

## Before you deploy: Fintech Domain Cutover Java

Quick start is above. For a real deployment you'll also need: The details below apply to Fintech Domain Cutover Java.

**Account & key**

**Fintech Domain Cutover Java:** Grab a key at the [Infrai console](https://infrai.cc) — one key and one bill across AI, email, storage and the rest, all plain REST. Billing & account docs: https://docs.infrai.cc.

**Fintech Domain Cutover Java: Email deliverability (required for real sending)**
- **Fintech Domain Cutover Java:** By default mail goes through a **shared** verified sender — fine for tests, but generic From + limited volume + shared reputation.
- **Fintech Domain Cutover Java:** For production, verify **your own** domain: `POST /v1/email/domain/verify` with `{"domain":"mail.yourco.com"}`, add the returned **SPF / DKIM / DMARC** DNS records, then send with `from: "you@mail.yourco.com"`.
- **Fintech Domain Cutover Java:** Use a dedicated subdomain and **warm it up** (ramp volume over days) to protect deliverability.
