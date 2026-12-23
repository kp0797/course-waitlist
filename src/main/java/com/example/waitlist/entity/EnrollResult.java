package com.example.waitlist.entity;

import java.util.List;

/**
 * @param waitlistPosition 1-based place in the queue, or null when the learner is not waiting
 * @param promoted         other learners who received a seat while this request was handled
 */
public record EnrollResult(EnrollOutcome outcome, Integer waitlistPosition, List<String> promoted) {
}
