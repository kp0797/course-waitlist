package com.example.waitlist.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record EnrollRequest(
        @NotNull @Pattern(regexp = LEARNER_ID, message = LEARNER_ID_MESSAGE) String learnerId) {

    /** The learner id format, shared with the drop request, which takes the id from the path. */
    public static final String LEARNER_ID = "[A-Za-z0-9_-]{1,64}";
    public static final String LEARNER_ID_MESSAGE = "must be 1 to 64 letters, digits, hyphens or underscores";
}
