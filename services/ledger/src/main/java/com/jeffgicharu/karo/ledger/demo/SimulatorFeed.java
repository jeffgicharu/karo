package com.jeffgicharu.karo.ledger.demo;

import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * What the demo's traffic simulator needs to pay like a real family: who still owes, and how much. Exists only
 * in the demo with {@code karo.demo.simulator-feed} switched on, answers only callers on the private network
 * that did not come through a proxy, and the gateway answers 404 for every internal path from outside. It
 * gives the admission number, the main guardian's phone hash and the balance: nothing the simulator does not
 * already know but the balance.
 */
@RestController
@Profile("demo")
@ConditionalOnBooleanProperty("karo.demo.simulator-feed")
@Hidden
class SimulatorFeed {

    private final JdbcClient jdbc;
    private final DemoProperties properties;

    SimulatorFeed(JdbcClient jdbc, DemoProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    @GetMapping("/internal/demo/balances")
    ResponseEntity<List<Balance>> balances(HttpServletRequest request) {
        if (!fromPrivateNetwork(request)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(jdbc.sql("""
                        select s.admission_number, a.balance_minor,
                               (select g.phone_hash from student_guardian sg join guardian g on g.id = sg.guardian_id
                                where sg.student_id = s.id order by sg.is_primary desc, g.full_name limit 1)
                                   as guardian_phone_hash
                        from student s join ledger_account a on a.student_id = s.id
                        where s.school_id = :school and s.status = 'ACTIVE'
                        order by s.admission_number
                        """)
                .param("school", properties.schoolId())
                .query((rs, n) -> new Balance(
                        rs.getString("admission_number"),
                        rs.getString("guardian_phone_hash"),
                        rs.getLong("balance_minor")))
                .list());
    }

    /** A direct call from inside the deployment: a private or loopback address, and no proxy in between. */
    static boolean fromPrivateNetwork(HttpServletRequest request) {
        if (request.getHeader("X-Forwarded-For") != null || request.getHeader("Forwarded") != null) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(request.getRemoteAddr());
            return address.isLoopbackAddress() || address.isSiteLocalAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /** @param balanceMinor what the student owes now, including fees not due yet; negative when in credit */
    record Balance(String admissionNumber, String guardianPhoneHash, long balanceMinor) {}
}
