package com.example.waitlist.entity;

import java.util.List;

/**
 * @param dropped  false when the learner held no seat, in which case nothing changed
 * @param promoted learners moved from the waitlist into open seats, in promotion order
 */
public record DropResult(boolean dropped, List<String> promoted) {
}
