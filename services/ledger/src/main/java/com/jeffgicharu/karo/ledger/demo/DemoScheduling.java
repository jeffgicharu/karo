package com.jeffgicharu.karo.ledger.demo;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Turns on scheduled work for the demo only: its nightly rebuild. */
@Configuration(proxyBeanMethods = false)
@Profile("demo")
@EnableScheduling
class DemoScheduling {}
