package com.example.waitlist.dto;

import java.util.List;

public record DropResponse(String learnerId, String outcome, List<String> promotedLearnerIds) {
}
