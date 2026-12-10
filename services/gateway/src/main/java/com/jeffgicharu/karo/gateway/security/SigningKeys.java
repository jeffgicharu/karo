package com.jeffgicharu.karo.gateway.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The RSA key every Karo token is signed with. Production supplies it as a deployment secret, so tokens
 * stay valid across restarts; local development generates a throwaway one.
 */
final class SigningKeys {

    private static final Logger log = LoggerFactory.getLogger(SigningKeys.class);

    private SigningKeys() {}

    /**
     * @param encodedKey Base64 of the key's PKCS#8 DER encoding, or blank to generate a key
     */
    static JWKSource<SecurityContext> load(String encodedKey) {
        return new ImmutableJWKSet<>(new JWKSet(rsaKey(encodedKey)));
    }

    static RSAKey rsaKey(String encodedKey) {
        try {
            if (encodedKey == null || encodedKey.isBlank()) {
                log.warn("No signing key configured; using a temporary key. Tokens will not survive a restart.");
                RSAKey generated = new RSAKeyGenerator(2048).generate();
                return new RSAKey.Builder(generated).keyIDFromThumbprint().build();
            }
            byte[] der = Base64.getDecoder().decode(encodedKey.strip());
            KeyFactory factory = KeyFactory.getInstance("RSA");
            var privateKey = (RSAPrivateCrtKey) factory.generatePrivate(new PKCS8EncodedKeySpec(der));
            var publicKey = (RSAPublicKey) factory.generatePublic(
                    new RSAPublicKeySpec(privateKey.getModulus(), privateKey.getPublicExponent()));
            return new RSAKey.Builder(publicKey)
                    .privateKey(privateKey)
                    .keyIDFromThumbprint()
                    .build();
        } catch (JOSEException | java.security.GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException(
                    "The configured signing key is not a Base64 PKCS#8 RSA key. Generate one with: openssl genpkey"
                            + " -algorithm RSA -pkeyopt rsa_keygen_bits:2048 | openssl pkcs8 -topk8 -nocrypt -outform DER"
                            + " | base64 -w0",
                    e);
        }
    }
}
