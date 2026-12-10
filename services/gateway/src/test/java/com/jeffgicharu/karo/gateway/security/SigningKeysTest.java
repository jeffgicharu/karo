package com.jeffgicharu.karo.gateway.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.KeyPairGenerator;
import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class SigningKeysTest {

    @Test
    void loadsAPkcs8RsaKeyAndNamesItByThumbprint() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        String encoded = Base64.getEncoder()
                .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());

        var key = SigningKeys.rsaKey(encoded);

        assertThat(key.isPrivate()).isTrue();
        assertThat(key.getKeyID()).isEqualTo(key.computeThumbprint().toString());
        assertThat(SigningKeys.rsaKey(encoded).getKeyID())
                .as("stable across restarts")
                .isEqualTo(key.getKeyID());
    }

    @Test
    void explainsHowToGenerateAKeyWhenTheSecretIsMalformed() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        byte[] pkcs8 = generator.generateKeyPair().getPrivate().getEncoded();
        // Dropping the PKCS#8 wrapper's first bytes stands in for a PKCS#1 key pasted by mistake.
        String malformed = Base64.getEncoder().encodeToString(Arrays.copyOfRange(pkcs8, 26, pkcs8.length));

        assertThatThrownBy(() -> SigningKeys.rsaKey(malformed))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("openssl pkcs8 -topk8");
    }

    @Test
    void generatesATemporaryKeyWhenNoneIsConfigured() {
        assertThat(SigningKeys.rsaKey("").isPrivate()).isTrue();
        assertThat(SigningKeys.rsaKey(null).isPrivate()).isTrue();
    }
}
