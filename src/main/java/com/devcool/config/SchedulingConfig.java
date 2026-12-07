package com.devcool.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** {@code @Scheduled} jobs; each one guards itself too (ADR-0001). The migrate task runs none. */
@Configuration
@EnableScheduling
@Profile("!migrate")
public class SchedulingConfig {}
