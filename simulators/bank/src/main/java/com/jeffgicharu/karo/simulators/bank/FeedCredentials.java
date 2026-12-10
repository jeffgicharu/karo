package com.jeffgicharu.karo.simulators.bank;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** The HTTP Basic credentials feed clients must present, as a legacy bank would issue them. */
@ConfigurationProperties("harambee.feed")
public record FeedCredentials(String username, String password) {}
