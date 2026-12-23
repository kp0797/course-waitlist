package com.example.waitlist;

import com.example.waitlist.RequestRejectedException.Reason;
import org.springframework.stereotype.Service;

/** Connects the offering's rules to learner records and turns refusals into clear errors. */
@Service
public class EnrollmentService {

    private final OfferingProperties properties;
    private final LearnerDirectory learners;
    private final CourseOffering offering;

    public EnrollmentService(OfferingProperties properties, LearnerDirectory learners) {
        this.properties = properties;
        this.learners = learners;
        this.offering = new CourseOffering(properties.capacity(),
                learnerId -> learners.hasCompleted(learnerId, properties.prerequisite()));
    }

    public EnrollResult enroll(String learnerId) {
        requireKnown(learnerId);
        EnrollResult result = offering.enroll(learnerId);
        if (result.outcome() == EnrollOutcome.PREREQUISITE_NOT_MET) {
            throw new RequestRejectedException(Reason.PREREQUISITE_NOT_MET,
                    "Learner '%s' has not completed %s, which %s requires."
                            .formatted(learnerId, properties.prerequisite(), properties.courseCode()));
        }
        return result;
    }

    public DropResult drop(String learnerId) {
        requireKnown(learnerId);
        DropResult result = offering.drop(learnerId);
        if (!result.dropped()) {
            throw new RequestRejectedException(Reason.NOT_ENROLLED,
                    "Learner '%s' does not hold a seat in %s, so there is nothing to drop."
                            .formatted(learnerId, properties.courseCode()));
        }
        return result;
    }

    public OfferingSnapshot snapshot() {
        return offering.snapshot();
    }

    private void requireKnown(String learnerId) {
        if (!learners.exists(learnerId)) {
            throw new RequestRejectedException(Reason.LEARNER_NOT_FOUND,
                    "Learner '%s' is not known.".formatted(learnerId));
        }
    }
}
