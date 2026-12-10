package com.jeffgicharu.karo.gateway.status;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * What the public status page checks.
 *
 * @param services internal services, checked through their actuator health endpoints
 * @param timeout how long one check may take before the service counts as down
 * @param cacheFor how long a result is reused, so visitors cannot load the services through the page
 */
@ConfigurationProperties("karo.status")
public record StatusProperties(List<Service> services, Duration timeout, Duration cacheFor) {

    public StatusProperties {
        services = services != null ? List.copyOf(services) : List.of();
        timeout = timeout != null ? timeout : Duration.ofSeconds(2);
        cacheFor = cacheFor != null ? cacheFor : Duration.ofSeconds(15);
    }

    /**
     * @param id stable identifier shown in the API
     * @param name what visitors see
     * @param healthUrl the service's actuator health endpoint on the internal network
     */
    public record Service(String id, String name, URI healthUrl) {}
}
