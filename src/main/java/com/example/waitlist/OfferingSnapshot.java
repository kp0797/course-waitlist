package com.example.waitlist;

import java.util.List;

/** A consistent, immutable view of the offering at one moment. */
public record OfferingSnapshot(int capacity, List<String> enrolled, List<String> waitlist) {

    public int availableSeats() {
        return capacity - enrolled.size();
    }
}
