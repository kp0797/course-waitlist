package com.example.waitlist.entity;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Seats and waitlist of the single course offering.
 *
 * <p>Invariants, true whenever no method is running:
 * <ul>
 *   <li>enrolled learners never exceed capacity;</li>
 *   <li>a learner is enrolled, waiting, or neither, and never appears twice;</li>
 *   <li>the waitlist keeps arrival order.</li>
 * </ul>
 *
 * <p>Every public method holds this object's lock, so each request is applied completely before the
 * next one starts.
 */
public class CourseOffering {

    private final int capacity;
    private final Predicate<String> meetsPrerequisite;
    private final Set<String> enrolled = new LinkedHashSet<>();
    private final Set<String> waitlist = new LinkedHashSet<>();

    public CourseOffering(int capacity, Predicate<String> meetsPrerequisite) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be at least 1");
        }
        this.capacity = capacity;
        this.meetsPrerequisite = meetsPrerequisite;
    }

    public synchronized EnrollResult enroll(String learnerId) {
        if (enrolled.contains(learnerId)) {
            return new EnrollResult(EnrollOutcome.ALREADY_ENROLLED, null, List.of());
        }
        boolean alreadyWaiting = waitlist.contains(learnerId);
        if (!meetsPrerequisite.test(learnerId)) {
            return alreadyWaiting
                    ? new EnrollResult(EnrollOutcome.ALREADY_WAITLISTED, positionOf(learnerId), List.of())
                    : new EnrollResult(EnrollOutcome.PREREQUISITE_NOT_MET, null, List.of());
        }

        // Everyone reaches a seat through the queue, so a newcomer cannot overtake an eligible learner
        // who was skipped earlier. Adding a learner who is already waiting keeps their original place.
        waitlist.add(learnerId);
        List<String> promoted = fillOpenSeats();

        if (promoted.remove(learnerId)) {
            return new EnrollResult(EnrollOutcome.ENROLLED, null, List.copyOf(promoted));
        }
        EnrollOutcome outcome = alreadyWaiting ? EnrollOutcome.ALREADY_WAITLISTED : EnrollOutcome.WAITLISTED;
        return new EnrollResult(outcome, positionOf(learnerId), List.copyOf(promoted));
    }

    public synchronized DropResult drop(String learnerId) {
        if (!enrolled.remove(learnerId)) {
            return new DropResult(false, List.of());
        }
        return new DropResult(true, List.copyOf(fillOpenSeats()));
    }

    public synchronized OfferingSnapshot snapshot() {
        return new OfferingSnapshot(capacity, List.copyOf(enrolled), List.copyOf(waitlist));
    }

    /** Fills open seats in arrival order. Ineligible learners are skipped but keep their place. */
    private List<String> fillOpenSeats() {
        List<String> promoted = new ArrayList<>();
        Iterator<String> queue = waitlist.iterator();
        while (enrolled.size() < capacity && queue.hasNext()) {
            String candidate = queue.next();
            if (meetsPrerequisite.test(candidate)) {
                queue.remove();
                enrolled.add(candidate);
                promoted.add(candidate);
            }
        }
        return promoted;
    }

    private int positionOf(String learnerId) {
        return List.copyOf(waitlist).indexOf(learnerId) + 1;
    }
}
