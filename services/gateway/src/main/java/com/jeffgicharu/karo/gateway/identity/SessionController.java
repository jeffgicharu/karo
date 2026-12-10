package com.jeffgicharu.karo.gateway.identity;

import com.jeffgicharu.karo.gateway.demo.DemoAccounts;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Sign-in for the web app. The browser receives only a session cookie; tokens never reach it (ADR 14).
 */
@RestController
@RequestMapping("/api/session")
class SessionController {

    private static final Logger log = LoggerFactory.getLogger(SessionController.class);

    /** Compared against when the email is unknown, so both cases take the same time. */
    private static final String UNKNOWN_ACCOUNT_HASH =
            "{bcrypt}$2a$10$7EqJtq98hPqEX7fNZaFWoO5n0Ge0GOFRZtm9eTqT0P1qM5sL8eP2W";

    private final StaffUsers staff;
    private final PasswordEncoder passwords;
    private final SignInThrottle throttle;
    private final SecurityContextRepository contexts;
    private final Optional<DemoAccounts> demo;
    private final ParentSignIn parents;
    private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

    SessionController(
            StaffUsers staff,
            PasswordEncoder passwords,
            SignInThrottle throttle,
            SecurityContextRepository contexts,
            Optional<DemoAccounts> demo,
            ParentSignIn parents) {
        this.staff = staff;
        this.passwords = passwords;
        this.throttle = throttle;
        this.contexts = contexts;
        this.demo = demo;
        this.parents = parents;
    }

    /** Who is signed in. Also issues the CSRF cookie the web app sends back on every change. */
    @GetMapping
    SessionView current(Authentication authentication, CsrfToken csrf) {
        csrf.getToken();
        KaroUser user = authentication != null && authentication.getPrincipal() instanceof KaroUser u ? u : null;
        return new SessionView(user != null, user, demo.isPresent());
    }

    @PostMapping("/login")
    ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest login, HttpServletRequest request, HttpServletResponse response) {
        String address = request.getRemoteAddr();
        if (throttle.isBlocked(login.email(), address)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", "Too many failed attempts. Try again in 15 minutes."));
        }
        var account = staff.findActiveByEmail(login.email());
        String hash = account.map(StaffUsers.StaffAccount::passwordHash).orElse(UNKNOWN_ACCOUNT_HASH);
        boolean matches = passwords.matches(login.password(), hash);
        if (account.isEmpty() || !matches) {
            throttle.recordFailure(login.email(), address);
            log.info("Failed sign-in for an account from {}", address);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "That email and password don't match an account."));
        }
        throttle.recordSuccess(login.email());
        KaroUser user = account.get().user();
        signIn(user, request, response);
        staff.recordSignIn(user.id());
        return ResponseEntity.ok(new SessionView(true, user, demo.isPresent()));
    }

    /** One-click sign-in as a demo persona. Exists only when the demo is enabled. */
    @PostMapping("/demo")
    ResponseEntity<?> demo(
            @Valid @RequestBody DemoRequest choice, HttpServletRequest request, HttpServletResponse response) {
        if (demo.isEmpty()) {
            return ResponseEntity.notFound().build();
        }
        return demo.get()
                .persona(choice.persona())
                .<ResponseEntity<?>>map(user -> {
                    signIn(user, request, response);
                    return ResponseEntity.ok(new SessionView(true, user, true));
                })
                .orElseGet(() -> ResponseEntity.badRequest().body(Map.of("message", "Unknown demo persona")));
    }

    /** Sends a parent a sign-in code. The answer is the same whether or not the number is registered. */
    @PostMapping("/otp")
    ResponseEntity<?> requestCode(@Valid @RequestBody CodeRequest body, HttpServletRequest request) {
        var phone = ParentSignIn.normalise(body.phone());
        if (phone.isEmpty()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Enter a Kenyan mobile number, such as 0712 345 678."));
        }
        var outcome = parents.requestCode(phone.get(), request.getRemoteAddr(), demo.isPresent());
        if (outcome.throttled()) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .body(Map.of("message", "Too many codes requested. Try again in 15 minutes."));
        }
        var answer = new java.util.LinkedHashMap<String, Object>();
        answer.put("message", "If this number belongs to a parent at a school using Karo, a code is on its way.");
        if (outcome.revealedCode() != null) {
            // The public demo's SMS only reach the provider's sandbox, so visitors see the code here instead.
            answer.put("demoCode", outcome.revealedCode());
        }
        return ResponseEntity.accepted().body(answer);
    }

    @PostMapping("/otp/verify")
    ResponseEntity<?> verifyCode(
            @Valid @RequestBody CodeAnswer body, HttpServletRequest request, HttpServletResponse response) {
        var phone = ParentSignIn.normalise(body.phone());
        var user = phone.flatMap(p -> parents.verify(p, body.code()));
        if (user.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "That code is wrong or has expired. Ask for a new one."));
        }
        signIn(user.get(), request, response);
        return ResponseEntity.ok(new SessionView(true, user.get(), demo.isPresent()));
    }

    @org.springframework.web.bind.annotation.ExceptionHandler(ParentSignIn.SignInUnavailableException.class)
    ResponseEntity<?> signInUnavailable(ParentSignIn.SignInUnavailableException e) {
        log.warn("Parent sign-in unavailable: {}", e.getMessage());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("message", "Sign-in is briefly unavailable. Try again in a minute."));
    }

    private void signIn(KaroUser user, HttpServletRequest request, HttpServletResponse response) {
        // A fresh session ID on sign-in, so a session fixed before sign-in is useless to an attacker.
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        var authentication = UsernamePasswordAuthenticationToken.authenticated(
                user,
                null,
                java.util.List.of(new SimpleGrantedAuthority(user.role().authority())));
        SecurityContext context = holder.createEmptyContext();
        context.setAuthentication(authentication);
        holder.setContext(context);
        contexts.saveContext(context, request, response);
    }

    record LoginRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(max = 128) String password) {}

    record DemoRequest(@NotBlank @Size(max = 32) String persona) {}

    record CodeRequest(@NotBlank @Size(max = 20) String phone) {}

    record CodeAnswer(
            @NotBlank @Size(max = 20) String phone,

            @NotBlank @jakarta.validation.constraints.Pattern(regexp = "\\d{6}") String code) {}

    record SessionView(boolean authenticated, KaroUser user, boolean demo) {}
}
