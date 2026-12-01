package com.github.irybov.operation;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

@ConfigurationProperties(prefix = "outbox.bill")
public record BillOutboxProperties(
		@DefaultValue("20") @Min(0) int batchSize,
        @DefaultValue("100") @Positive int parallelThreshold,
        @DefaultValue("7d") @NotNull Duration retention,
        @DefaultValue("1000") @Positive int cleanupBatchSize) 
{}
