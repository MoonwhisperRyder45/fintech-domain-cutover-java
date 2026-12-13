import java.net.URI;
import java.time.Duration;
import java.util.Map;

public record FintechConfiguration(
        URI baseUrl,
        String apiKey,
        String sendingDomain,
        String dkimName,
        String dkimContent,
        int port,
        Duration requestTimeout) {

    public static FintechConfiguration load(Map<String, String> env, String[] args) {
        String key = required(env, "INFRAI_API_KEY");
        String domain = required(env, "SENDING_DOMAIN");
        String dkimName = required(env, "DKIM_NAME");
        String dkimContent = required(env, "DKIM_CONTENT");
        String base = env.getOrDefault("INFRAI_BASE_URL", "https://api.infrai.cc");
        int port = Integer.parseInt(argument(args, "--port=", env.getOrDefault("PORT", "8080")));
        return new FintechConfiguration(URI.create(base), key, domain, dkimName, dkimContent,
                port, Duration.ofSeconds(15));
    }

    private static String required(Map<String, String> env, String name) {
        String value = env.get(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
        return value;
    }

    private static String argument(String[] args, String prefix, String fallback) {
        for (String arg : args) {
            if (arg.startsWith(prefix)) return arg.substring(prefix.length());
        }
        return fallback;
    }
}
