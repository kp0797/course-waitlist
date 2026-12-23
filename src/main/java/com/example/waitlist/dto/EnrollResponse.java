package com.example.waitlist.dto;

import com.example.waitlist.entity.EnrollOutcome;

public record EnrollResponse(String learnerId, EnrollOutcome outcome, Integer waitlistPosition) {
}
