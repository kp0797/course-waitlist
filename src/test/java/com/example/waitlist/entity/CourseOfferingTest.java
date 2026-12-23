package com.example.waitlist.entity;

import static com.example.waitlist.entity.EnrollOutcome.ALREADY_ENROLLED;
import static com.example.waitlist.entity.EnrollOutcome.ALREADY_WAITLISTED;
import static com.example.waitlist.entity.EnrollOutcome.ENROLLED;
import static com.example.waitlist.entity.EnrollOutcome.PREREQUISITE_NOT_MET;
import static com.example.waitlist.entity.EnrollOutcome.WAITLISTED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class CourseOfferingTest {

    /** Learners who currently fail the prerequisite; tests change this to model eligibility changing. */
    private final Set<String> ineligible = new HashSet<>();

    private CourseOffering offeringWithCapacity(int capacity) {
        return new CourseOffering(capacity, learner -> !ineligible.contains(learner));
    }

    private static void enrollAll(CourseOffering offering, String... learners) {
        for (String learner : learners) {
            offering.enroll(learner);
        }
    }

    private static void assertState(CourseOffering offering, List<String> enrolled, List<String> waitlist) {
        assertThat(offering.snapshot().enrolled()).containsExactlyElementsOf(enrolled);
        assertThat(offering.snapshot().waitlist()).containsExactlyElementsOf(waitlist);
    }

    @Test
    void rejectsCapacityBelowOne() {
        assertThatThrownBy(() -> offeringWithCapacity(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Nested
    @DisplayName("Enrolling")
    class Enrolling {

        @Test
        void eligibleLearnerGetsAnAvailableSeat() {
            CourseOffering offering = offeringWithCapacity(2);

            assertThat(offering.enroll("ana").outcome()).isEqualTo(ENROLLED);

            assertState(offering, List.of("ana"), List.of());
            assertThat(offering.snapshot().availableSeats()).isEqualTo(1);
        }

        @Test
        void eligibleLearnersJoinTheWaitlistInOrderWhenFull() {
            CourseOffering offering = offeringWithCapacity(1);
            offering.enroll("ana");

            assertThat(offering.enroll("ben")).isEqualTo(new EnrollResult(WAITLISTED, 1, List.of()));
            assertThat(offering.enroll("cy")).isEqualTo(new EnrollResult(WAITLISTED, 2, List.of()));

            assertState(offering, List.of("ana"), List.of("ben", "cy"));
        }

        @Test
        void repeatRequestFromEnrolledLearnerChangesNothing() {
            CourseOffering offering = offeringWithCapacity(2);
            offering.enroll("ana");

            assertThat(offering.enroll("ana").outcome()).isEqualTo(ALREADY_ENROLLED);

            assertState(offering, List.of("ana"), List.of());
        }

        @Test
        void repeatRequestFromWaitingLearnerKeepsTheirOriginalPlace() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben", "cy");

            assertThat(offering.enroll("ben")).isEqualTo(new EnrollResult(ALREADY_WAITLISTED, 1, List.of()));

            assertState(offering, List.of("ana"), List.of("ben", "cy"));
        }

        @Test
        void enrolledLearnerWhoLosesThePrerequisiteKeepsTheirSeat() {
            CourseOffering offering = offeringWithCapacity(1);
            offering.enroll("ana");
            ineligible.add("ana");

            assertThat(offering.enroll("ana").outcome()).isEqualTo(ALREADY_ENROLLED);

            assertState(offering, List.of("ana"), List.of());
        }

        @Test
        void learnerWithoutPrerequisiteIsRefusedWhenSeatsAreOpen() {
            CourseOffering offering = offeringWithCapacity(1);
            ineligible.add("ana");

            assertThat(offering.enroll("ana").outcome()).isEqualTo(PREREQUISITE_NOT_MET);

            assertState(offering, List.of(), List.of());
        }

        @Test
        void learnerWithoutPrerequisiteDoesNotJoinTheWaitlistWhenFull() {
            CourseOffering offering = offeringWithCapacity(1);
            offering.enroll("ana");
            ineligible.add("ben");

            assertThat(offering.enroll("ben").outcome()).isEqualTo(PREREQUISITE_NOT_MET);

            assertState(offering, List.of("ana"), List.of());
        }
    }

    @Nested
    @DisplayName("Dropping and promotion")
    class Dropping {

        @Test
        void opensASeatWhenNobodyIsWaiting() {
            CourseOffering offering = offeringWithCapacity(1);
            offering.enroll("ana");

            assertThat(offering.drop("ana")).isEqualTo(new DropResult(true, List.of()));

            assertState(offering, List.of(), List.of());
            assertThat(offering.snapshot().availableSeats()).isEqualTo(1);
        }

        @Test
        void promotesWaitingLearnersInArrivalOrder() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben", "cy", "dee");

            assertThat(offering.drop("ana").promoted()).containsExactly("ben");
            assertThat(offering.drop("ben").promoted()).containsExactly("cy");

            assertState(offering, List.of("cy"), List.of("dee"));
        }

        @Test
        void repeatedDropChangesNothingAndDoesNotPromoteAgain() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben", "cy");
            offering.drop("ana");

            assertThat(offering.drop("ana")).isEqualTo(new DropResult(false, List.of()));

            assertState(offering, List.of("ben"), List.of("cy"));
        }

        @Test
        void waitingLearnerHoldsNoSeatToDrop() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben");

            assertThat(offering.drop("ben").dropped()).isFalse();

            assertState(offering, List.of("ana"), List.of("ben"));
        }

        @Test
        void droppedLearnerRejoinsAtTheBackOfTheQueue() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben", "cy");
            offering.drop("ana");

            assertThat(offering.enroll("ana").waitlistPosition()).isEqualTo(2);

            assertState(offering, List.of("ben"), List.of("cy", "ana"));
        }
    }

    @Nested
    @DisplayName("Policy: ineligible waiting learners are skipped but keep their place")
    class SkipAndRetain {

        @Test
        void skipsIneligibleLearnerAtTheFrontAndPromotesTheNextEligibleOne() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben", "cy");
            ineligible.add("ben");

            assertThat(offering.drop("ana").promoted()).containsExactly("cy");

            assertState(offering, List.of("cy"), List.of("ben"));
        }

        @Test
        void ineligibleWaitingLearnerWhoAsksAgainKeepsTheirPlace() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben", "cy");
            ineligible.add("ben");

            assertThat(offering.enroll("ben")).isEqualTo(new EnrollResult(ALREADY_WAITLISTED, 1, List.of()));

            assertState(offering, List.of("ana"), List.of("ben", "cy"));
        }

        @Test
        void skippedLearnerIsPromotedFirstOnceEligibleAgain() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben", "cy", "dee");
            ineligible.add("ben");
            offering.drop("ana");
            ineligible.remove("ben");

            assertThat(offering.drop("cy").promoted()).containsExactly("ben");

            assertState(offering, List.of("ben"), List.of("dee"));
        }

        @Test
        void seatStaysOpenWhenNobodyWaitingIsEligible() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben");
            ineligible.add("ben");

            assertThat(offering.drop("ana").promoted()).isEmpty();

            assertState(offering, List.of(), List.of("ben"));
        }

        @Test
        void oneDropFillsEveryOpenSeatOnceWaitingLearnersAreEligibleAgain() {
            CourseOffering offering = offeringWithCapacity(2);
            enrollAll(offering, "ana", "ben", "cy", "dee", "eve");
            ineligible.addAll(List.of("cy", "dee", "eve"));
            offering.drop("ana");
            ineligible.clear();

            assertThat(offering.drop("ben").promoted()).containsExactly("cy", "dee");

            assertState(offering, List.of("cy", "dee"), List.of("eve"));
        }

        @Test
        void ineligibleWaitingLearnerDoesNotBlockAnEligibleNewcomer() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben");
            ineligible.add("ben");
            offering.drop("ana");

            assertThat(offering.enroll("cy").outcome()).isEqualTo(ENROLLED);

            assertState(offering, List.of("cy"), List.of("ben"));
        }

        @Test
        void newcomerCannotOvertakeAWaitingLearnerWhoBecameEligible() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben");
            ineligible.add("ben");
            offering.drop("ana");
            ineligible.remove("ben");

            assertThat(offering.enroll("cy")).isEqualTo(new EnrollResult(WAITLISTED, 1, List.of("ben")));

            assertState(offering, List.of("ben"), List.of("cy"));
        }

        @Test
        void waitingLearnerCanClaimAnOpenSeatByAskingAgainOnceEligible() {
            CourseOffering offering = offeringWithCapacity(1);
            enrollAll(offering, "ana", "ben");
            ineligible.add("ben");
            offering.drop("ana");
            assertThat(offering.enroll("ben").outcome()).isEqualTo(ALREADY_WAITLISTED);
            ineligible.remove("ben");

            assertThat(offering.enroll("ben").outcome()).isEqualTo(ENROLLED);

            assertState(offering, List.of("ben"), List.of());
        }
    }
}
