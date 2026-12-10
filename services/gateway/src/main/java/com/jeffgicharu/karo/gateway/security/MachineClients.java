package com.jeffgicharu.karo.gateway.security;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

/**
 * The machine clients allowed to request tokens, from configuration. Unlike Spring's in-memory repository
 * it may be empty, which is the normal state until a client such as the simulator is configured.
 */
final class MachineClients implements RegisteredClientRepository {

    private final Map<String, RegisteredClient> byClientId;

    MachineClients(Iterable<GatewayProperties.Client> clients) {
        var map = new java.util.LinkedHashMap<String, RegisteredClient>();
        for (GatewayProperties.Client client : clients) {
            map.put(client.id(), toRegisteredClient(client));
        }
        this.byClientId = Map.copyOf(map);
    }

    @Override
    public void save(RegisteredClient registeredClient) {
        throw new UnsupportedOperationException("Machine clients come from configuration");
    }

    @Override
    public RegisteredClient findById(String id) {
        return byClientId.values().stream()
                .collect(Collectors.toMap(RegisteredClient::getId, Function.identity()))
                .get(id);
    }

    @Override
    public RegisteredClient findByClientId(String clientId) {
        return byClientId.get(clientId);
    }

    private static RegisteredClient toRegisteredClient(GatewayProperties.Client client) {
        return RegisteredClient.withId(
                        UUID.nameUUIDFromBytes(client.id().getBytes()).toString())
                .clientId(client.id())
                .clientSecret(client.secretHash())
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.CLIENT_CREDENTIALS)
                .scopes(scopes -> scopes.addAll(client.scopes() == null ? java.util.List.of() : client.scopes()))
                .tokenSettings(TokenSettings.builder()
                        .accessTokenTimeToLive(Duration.ofMinutes(10))
                        .build())
                .build();
    }
}
