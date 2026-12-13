import java.io.IOException;
import java.util.List;

public final class DomainOnboardingService {
    private final InfraiClient infrai;
    private final FintechConfiguration config;

    public DomainOnboardingService(InfraiClient infrai, FintechConfiguration config) {
        this.infrai = infrai;
        this.config = config;
    }

    public OnboardingResult onboard() throws IOException, InterruptedException {
        String domain = config.sendingDomain();
        String run = "domain-onboarding:" + domain;
        InfraiClient.Envelope domainReply = infrai.addDnsDomain(domain, run + ":zone");
        String zoneId = InfraiClient.stringField(domainReply.rawJson(), "zone_id");

        List<DnsRecord> records = List.of(
                new DnsRecord("TXT", "@", "v=spf1 include:infrai.cc ~all"),
                new DnsRecord("TXT", config.dkimName(), config.dkimContent()),
                new DnsRecord("TXT", "_dmarc", "v=DMARC1; p=quarantine; rua=mailto:dmarc@" + domain));
        for (int i = 0; i < records.size(); i++) {
            DnsRecord record = records.get(i);
            infrai.upsertDnsRecord(zoneId, record.type(), record.name(), record.content(), 300,
                    run + ":record:" + i);
        }

        InfraiClient.Envelope verification = infrai.verifyEmailDomain(domain, run + ":verify");
        return new OnboardingResult(domain, zoneId,
                InfraiClient.stringField(verification.rawJson(), "status"), records.size());
    }

    private record DnsRecord(String type, String name, String content) {}
    public record OnboardingResult(String domain, String zoneId, String verificationStatus, int recordsWritten) {}
}
