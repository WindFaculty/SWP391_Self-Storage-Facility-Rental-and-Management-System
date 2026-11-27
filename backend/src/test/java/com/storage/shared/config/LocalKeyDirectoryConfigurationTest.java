package com.storage.shared.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class LocalKeyDirectoryConfigurationTest {

    private final LocalKeyDirectoryEnvironmentPostProcessor processor =
            new LocalKeyDirectoryEnvironmentPostProcessor();

    @Test
    void loadsGoogleAndVnPayCredentialsFromKeyDirectoryIncludingAlternateLocalCallbackPort(@TempDir Path tempDir)
            throws Exception {
        Files.writeString(tempDir.resolve("Vnpay_tmn_code.key"), "ABCD1234\r\n");
        Files.writeString(tempDir.resolve("Vnpay_secret.key"), "TESTSECRETKEY\n");
        Files.writeString(tempDir.resolve("client_secret_test.apps.googleusercontent.com.json"), """
                {"web":{
                  "client_id":"test-client-id.apps.googleusercontent.com",
                  "client_secret":"test-client-secret",
                  "redirect_uris":["http://localhost:8088/api/v1/login/oauth2/code/google"]
                }}
                """);

        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("local");
        env.getPropertySources().addFirst(new MapPropertySource("testOverrides", Map.of(
                "app.local-key-dir", tempDir.toString()
        )));

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getProperty("vnpay.tmn-code")).isEqualTo("ABCD1234");
        assertThat(env.getProperty("vnpay.hash-secret")).isEqualTo("TESTSECRETKEY");
        assertThat(env.getProperty("app.google.enabled")).isEqualTo("true");
        assertThat(env.getProperty("app.google.client-id")).isEqualTo("test-client-id.apps.googleusercontent.com");
        assertThat(env.getProperty("app.google.client-secret")).isEqualTo("test-client-secret");
        assertThat(env.getProperty("app.google.redirect-uri"))
                .isEqualTo("http://localhost:8088/api/v1/login/oauth2/code/google");
        assertThat(env.getProperty("app.google.callback-port", Integer.class)).isEqualTo(8088);
    }

    @Test
    void skipsKeyDirectoryWhenTestProfileIsActive(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("client_secret_test.json"), """
                {"web":{
                  "client_id":"id",
                  "client_secret":"secret",
                  "redirect_uris":["http://localhost:8080/api/v1/login/oauth2/code/google"]
                }}
                """);

        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("test");
        env.getPropertySources().addFirst(new MapPropertySource("testOverrides", Map.of(
                "app.local-key-dir", tempDir.toString()
        )));

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getPropertySources().contains(LocalKeyDirectoryEnvironmentPostProcessor.PROPERTY_SOURCE_NAME))
                .isFalse();
    }

    @Test
    void respectsExplicitGoogleLoginDisabledOverride(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve("client_secret_test.json"), """
                {"web":{
                  "client_id":"id",
                  "client_secret":"secret",
                  "redirect_uris":["http://localhost:8080/api/v1/login/oauth2/code/google"]
                }}
                """);

        StandardEnvironment env = new StandardEnvironment();
        env.setActiveProfiles("local");
        env.getPropertySources().addFirst(new MapPropertySource("testOverrides", Map.of(
                "app.local-key-dir", tempDir.toString(),
                "GOOGLE_LOGIN_ENABLED", "false"
        )));

        processor.postProcessEnvironment(env, new SpringApplication());

        assertThat(env.getProperty("app.google.client-id")).isNull();
    }

    @Test
    void resolvesAdditionalCallbackPortOnlyForDifferentLocalHttpPorts() {
        assertThat(GoogleClientConfiguration.resolveAdditionalCallbackPort(
                8080, 0, "http://localhost:8088/api/v1/login/oauth2/code/google")).isEqualTo(8088);
        assertThat(GoogleClientConfiguration.resolveAdditionalCallbackPort(
                8080, 0, "http://localhost:8080/api/v1/login/oauth2/code/google")).isZero();
        assertThat(GoogleClientConfiguration.resolveAdditionalCallbackPort(
                8080, 0, "https://storage.example.com/api/v1/login/oauth2/code/google")).isZero();
        assertThat(GoogleClientConfiguration.resolveAdditionalCallbackPort(
                8080, 8089, "http://localhost:8088/api/v1/login/oauth2/code/google")).isEqualTo(8089);
    }

    @Test
    void tomcatCustomizerOpensAdditionalCallbackConnectorAlongsidePrimaryPort() throws Exception {
        int primaryPort;
        int callbackPort;
        try (ServerSocket primary = new ServerSocket(0); ServerSocket callback = new ServerSocket(0)) {
            primaryPort = primary.getLocalPort();
            callbackPort = callback.getLocalPort();
        }

        GoogleClientConfiguration config = new GoogleClientConfiguration();
        TomcatServletWebServerFactory factory = new TomcatServletWebServerFactory(primaryPort);
        config.googleOAuthCallbackConnector(
                primaryPort,
                0,
                "http://localhost:" + callbackPort + "/api/v1/login/oauth2/code/google"
        ).customize(factory);

        var server = factory.getWebServer();
        server.start();
        try {
            try (Socket s1 = new Socket("127.0.0.1", primaryPort);
                 Socket s2 = new Socket("127.0.0.1", callbackPort)) {
                assertThat(s1.isConnected()).isTrue();
                assertThat(s2.isConnected()).isTrue();
            }
        } finally {
            server.stop();
        }
    }
}
