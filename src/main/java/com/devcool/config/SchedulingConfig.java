package com.devcool.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Enables {@code @Scheduled}; the migrate task runs no jobs. */
@Configuration
@EnableScheduling
@Profile("!migrate")
public class SchedulingConfig {}
