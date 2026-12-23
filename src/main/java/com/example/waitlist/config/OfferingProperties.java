package com.example.waitlist.config;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.core.io.Resource;
import org.springframework.validation.annotation.Validated;

/** @param learnersFile JSON object of learner id to completed course codes */
@Validated
@ConfigurationProperties("offering")
public record OfferingProperties(
        @NotBlank String courseCode,
        @NotBlank String prerequisite,
        @Min(1) int capacity,
        @NotNull Resource learnersFile) {
}
