package com.storage.shared.config;

import org.apache.catalina.connector.Connector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.*;
import org.springframework.security.oauth2.client.registration.*;
import org.springframework.security.oauth2.core.*;

import java.net.URI;

@Configuration
@ConditionalOnProperty(name = "app.google.enabled", havingValue = "true")
public class GoogleClientConfiguration {
    private static final Logger log = LoggerFactory.getLogger(GoogleClientConfiguration.class);

    @Bean public ClientRegistrationRepository googleClients(
            @Value("${app.google.client-id:}") String id, @Value("${app.google.client-secret:}") String secret,
            @Value("${app.google.redirect-uri:}") String redirect) {
        if (id.isBlank() || secret.isBlank() || redirect.isBlank())
            throw new IllegalArgumentException("Enabled Google login requires client ID, secret and redirect URI");
        return new InMemoryClientRegistrationRepository(ClientRegistration.withRegistrationId("google")
                .clientId(id).clientSecret(secret).clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri(redirect)
                .scope("openid", "email", "profile").authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token").jwkSetUri("https://www.googleapis.com/oauth2/v3/certs")
                .issuerUri("https://accounts.google.com").userInfoUri("https://openidconnect.googleapis.com/v1/userinfo")
                .userNameAttributeName("sub").clientName("Google").build());
    }

    @Bean
    public WebServerFactoryCustomizer<TomcatServletWebServerFactory> googleOAuthCallbackConnector(
            @Value("${server.port:8080}") int serverPort,
            @Value("${app.google.callback-port:0}") int configuredCallbackPort,
            @Value("${app.google.redirect-uri:}") String redirectUri) {
        int callbackPort = resolveAdditionalCallbackPort(serverPort, configuredCallbackPort, redirectUri);
        return factory -> {
            if (callbackPort > 0 && callbackPort != serverPort) {
                Connector connector = new Connector(TomcatServletWebServerFactory.DEFAULT_PROTOCOL);
                connector.setPort(callbackPort);
                factory.addAdditionalConnectors(connector);
                log.info("Enabled additional local Google OAuth callback connector on port {}", callbackPort);
            }
        };
    }

    static int resolveAdditionalCallbackPort(int serverPort, int configuredCallbackPort, String redirectUri) {
        if (configuredCallbackPort > 0 && configuredCallbackPort != serverPort) {
            return configuredCallbackPort;
        }
        if (redirectUri == null || redirectUri.isBlank()) {
            return 0;
        }
        try {
            URI uri = URI.create(redirectUri.trim());
            boolean isLocalHttp = "http".equalsIgnoreCase(uri.getScheme())
                    && ("localhost".equalsIgnoreCase(uri.getHost()) || "127.0.0.1".equals(uri.getHost()));
            int port = uri.getPort();
            String path = uri.getPath();
            if (isLocalHttp && port > 0 && port != serverPort
                    && path != null && path.endsWith("/login/oauth2/code/google")) {
                return port;
            }
        } catch (IllegalArgumentException ignored) {
            return 0;
        }
        return 0;
    }
}
