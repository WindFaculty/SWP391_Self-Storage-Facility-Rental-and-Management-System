package com.storage.shared.config;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.json.JsonParserFactory;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.Profiles;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Loads Git-ignored local development credentials from the repository {@code key/} directory
 * when running the {@code local} profile (outside tests) and explicit environment/CLI overrides
 * are absent.
 */
public class LocalKeyDirectoryEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String PROPERTY_SOURCE_NAME = "localKeyDirectory";
    private static final String OAUTH_CALLBACK_SUFFIX = "/login/oauth2/code/google";

    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.acceptsProfiles(Profiles.of("local"))
                || environment.acceptsProfiles(Profiles.of("test"))) {
            return;
        }
        if ("false".equalsIgnoreCase(environment.getProperty("app.local-key-dir.enabled"))) {
            return;
        }

        Path keyDir = resolveKeyDirectory(environment);
        if (keyDir == null) {
            return;
        }

        Map<String, Object> properties = new LinkedHashMap<>();
        loadVnPayCredentials(environment, keyDir, properties);
        loadGoogleCredentials(environment, keyDir, properties);

        if (!properties.isEmpty()) {
            MapPropertySource source = new MapPropertySource(PROPERTY_SOURCE_NAME, properties);
            if (environment.getPropertySources().contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
                environment.getPropertySources().addAfter(
                        StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, source);
            } else {
                environment.getPropertySources().addFirst(source);
            }
        }
    }

    private Path resolveKeyDirectory(ConfigurableEnvironment environment) {
        String configured = environment.getProperty("app.local-key-dir");
        if (configured == null || configured.isBlank()) {
            configured = environment.getProperty("LOCAL_KEY_DIR");
        }
        if (configured != null && !configured.isBlank()) {
            Path candidate = Path.of(configured.trim());
            return Files.isDirectory(candidate) ? candidate : null;
        }
        for (Path candidate : List.of(Path.of("key"), Path.of("..", "key"))) {
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private void loadVnPayCredentials(ConfigurableEnvironment environment, Path keyDir, Map<String, Object> target) {
        if (!hasExplicitOverride(environment, "VNPAY_TMN_CODE", "vnpay.tmn-code")) {
            String tmnCode = readTrimmedFile(keyDir.resolve("Vnpay_tmn_code.key"));
            if (!tmnCode.isBlank()) {
                target.put("vnpay.tmn-code", tmnCode);
            }
        }
        if (!hasExplicitOverride(environment, "VNPAY_HASH_SECRET", "vnpay.hash-secret")) {
            String hashSecret = readTrimmedFile(keyDir.resolve("Vnpay_secret.key"));
            if (!hashSecret.isBlank()) {
                target.put("vnpay.hash-secret", hashSecret);
            }
        }
    }

    private void loadGoogleCredentials(ConfigurableEnvironment environment, Path keyDir, Map<String, Object> target) {
        if (hasExplicitOverride(environment, "GOOGLE_CLIENT_ID", "app.google.client-id")
                || hasExplicitOverride(environment, "GOOGLE_CLIENT_SECRET", "app.google.client-secret")) {
            return;
        }
        String explicitEnabled = readExplicitOverride(environment, "GOOGLE_LOGIN_ENABLED", "app.google.enabled");
        if ("false".equalsIgnoreCase(explicitEnabled)) {
            return;
        }

        List<Path> matches;
        try (Stream<Path> stream = Files.list(keyDir)) {
            matches = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> {
                        String name = path.getFileName().toString();
                        return name.startsWith("client_secret") && name.endsWith(".json");
                    })
                    .toList();
        } catch (IOException ignored) {
            return;
        }
        if (matches.size() != 1) {
            return;
        }

        Map<String, Object> parsed;
        try {
            String raw = Files.readString(matches.getFirst(), StandardCharsets.UTF_8);
            parsed = JsonParserFactory.getJsonParser().parseMap(raw);
        } catch (IOException | RuntimeException ignored) {
            return;
        }

        Object webObj = parsed.get("web");
        if (!(webObj instanceof Map<?, ?> web)) {
            return;
        }

        String clientId = asTrimmedString(web.get("client_id"));
        String clientSecret = asTrimmedString(web.get("client_secret"));
        if (clientId.isBlank() || clientSecret.isBlank()) {
            return;
        }

        int serverPort = environment.getProperty("server.port", Integer.class, 8080);
        String contextPath = environment.getProperty("server.servlet.context-path", "/api/v1");
        String explicitRedirect = readExplicitOverride(environment, "GOOGLE_REDIRECT_URI", "app.google.redirect-uri");
        String selectedRedirect = !explicitRedirect.isBlank()
                ? explicitRedirect
                : selectLocalRedirectUri(web.get("redirect_uris"), serverPort, contextPath);

        if (selectedRedirect.isBlank()) {
            return;
        }

        target.put("app.google.client-id", clientId);
        target.put("app.google.client-secret", clientSecret);
        if (explicitRedirect.isBlank()) {
            target.put("app.google.redirect-uri", selectedRedirect);
        }
        if (explicitEnabled.isBlank()) {
            target.put("app.google.enabled", "true");
        }
        if (!hasExplicitOverride(environment, "GOOGLE_CALLBACK_PORT", "app.google.callback-port")) {
            int callbackPort = GoogleClientConfiguration.resolveAdditionalCallbackPort(serverPort, 0, selectedRedirect);
            if (callbackPort > 0) {
                target.put("app.google.callback-port", callbackPort);
            }
        }
    }

    private String selectLocalRedirectUri(Object redirectUrisObj, int serverPort, String contextPath) {
        if (!(redirectUrisObj instanceof List<?> rawList)) {
            return "";
        }
        String normalizedContext = contextPath == null ? "" : contextPath.replaceAll("/+$", "");
        String expectedPath = normalizedContext + OAUTH_CALLBACK_SUFFIX;
        String preferred = "http://localhost:" + serverPort + expectedPath;

        String fallbackLocal = "";
        for (Object item : rawList) {
            String candidate = asTrimmedString(item);
            if (candidate.equals(preferred)) {
                return candidate;
            }
            if (fallbackLocal.isBlank() && isMatchingLocalCallback(candidate, expectedPath)) {
                fallbackLocal = candidate;
            }
        }
        return fallbackLocal;
    }

    private boolean isMatchingLocalCallback(String candidate, String expectedPath) {
        try {
            URI uri = URI.create(candidate);
            return "http".equalsIgnoreCase(uri.getScheme())
                    && ("localhost".equalsIgnoreCase(uri.getHost()) || "127.0.0.1".equals(uri.getHost()))
                    && uri.getPort() > 0
                    && expectedPath.equals(uri.getPath());
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private boolean hasExplicitOverride(ConfigurableEnvironment environment, String envName, String propertyName) {
        return !readExplicitOverride(environment, envName, propertyName).isBlank();
    }

    private String readExplicitOverride(ConfigurableEnvironment environment, String envName, String propertyName) {
        for (PropertySource<?> source : environment.getPropertySources()) {
            String name = source.getName();
            if (name.startsWith("Config resource") || name.equals("applicationConfig")
                    || name.equals(PROPERTY_SOURCE_NAME)) {
                continue;
            }
            for (String key : List.of(propertyName, envName)) {
                Object value = source.getProperty(key);
                if (value != null && !value.toString().isBlank()) {
                    return value.toString().trim();
                }
            }
        }
        return "";
    }

    private String readTrimmedFile(Path path) {
        if (!Files.isRegularFile(path)) {
            return "";
        }
        try {
            return Files.readString(path, StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            return "";
        }
    }

    private String asTrimmedString(Object value) {
        return value == null ? "" : value.toString().trim();
    }
}
