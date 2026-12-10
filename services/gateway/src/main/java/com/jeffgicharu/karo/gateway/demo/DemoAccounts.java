package com.jeffgicharu.karo.gateway.demo;

import com.jeffgicharu.karo.gateway.identity.KaroUser;
import com.jeffgicharu.karo.gateway.identity.ParentSignIn;
import com.jeffgicharu.karo.gateway.identity.StaffUsers;
import com.jeffgicharu.karo.security.Role;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * The demo's one-click personas. Their accounts exist so their actions are attributable like anyone
 * else's, but each has a random password nobody knows: the only way in is the demo button.
 */
@Component
@ConditionalOnBooleanProperty("karo.demo.enabled")
public class DemoAccounts implements ApplicationRunner {

    private final StaffUsers staff;
    private final PasswordEncoder passwords;
    private final Map<String, KaroUser> personas;

    DemoAccounts(StaffUsers staff, PasswordEncoder passwords, DemoProperties properties) {
        this.staff = staff;
        this.passwords = passwords;
        UUID school = properties.schoolId();
        this.personas = Map.of(
                "bursar",
                new KaroUser(
                        UUID.fromString("9b1d6f3e-2c4a-4e7b-8f10-5a6b7c8d9e01"),
                        "Peter Otieno",
                        Role.BURSAR,
                        school,
                        "bursar@mwangaza.demo",
                        null),
                "head",
                new KaroUser(
                        UUID.fromString("9b1d6f3e-2c4a-4e7b-8f10-5a6b7c8d9e02"),
                        "Grace Wambui",
                        Role.SCHOOL_ADMIN,
                        school,
                        "head@mwangaza.demo",
                        null));
    }

    @Override
    public void run(ApplicationArguments args) {
        for (KaroUser user : personas.values()) {
            staff.create(
                    user.id(), user.email(), user.displayName(), unguessablePassword(), user.role(), user.schoolId());
        }
    }

    public Optional<KaroUser> persona(String name) {
        if ("parent".equals(name)) {
            // James Mwangi has two children at the demo school; parents have no staff account.
            return Optional.of(ParentSignIn.parent("254700000103", "James Mwangi"));
        }
        return Optional.ofNullable(personas.get(name));
    }

    private String unguessablePassword() {
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        return passwords.encode(Base64.getEncoder().encodeToString(random));
    }
}
