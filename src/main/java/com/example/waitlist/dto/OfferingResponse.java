package com.example.waitlist.dto;

import java.util.List;

public record OfferingResponse(String courseCode, String prerequisite, int capacity, int availableSeats,
                               List<String> enrolled, List<String> waitlist) {
}
