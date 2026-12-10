package com.jeffgicharu.karo.gateway.status;

import java.time.Duration;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public, unauthenticated status for the status page. Reveals only up or down per component. */
@RestController
class StatusController {

    private final StatusService status;

    StatusController(StatusService status) {
        this.status = status;
    }

    @GetMapping("/api/status")
    ResponseEntity<StatusReport> status() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.maxAge(Duration.ofSeconds(15)).cachePublic())
                .body(status.current());
    }
}
