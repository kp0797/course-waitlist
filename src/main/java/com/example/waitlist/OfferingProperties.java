package com.example.waitlist;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import java.util.Map;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** @param learners completed course codes by learner id */
@Validated
@ConfigurationProperties("offering")
public record OfferingProperties(
        @NotBlank String courseCode,
        @NotBlank String prerequisite,
        @Min(1) int capacity,
        @NotEmpty Map<String, Set<String>> learners) {
}
