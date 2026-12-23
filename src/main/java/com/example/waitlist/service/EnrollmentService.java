package com.example.waitlist.service;

import com.example.waitlist.config.OfferingProperties;
import com.example.waitlist.entity.CourseOffering;
import com.example.waitlist.entity.DropResult;
import com.example.waitlist.entity.EnrollOutcome;
import com.example.waitlist.entity.EnrollResult;
import com.example.waitlist.entity.OfferingSnapshot;
import com.example.waitlist.exception.RequestRejectedException.Reason;
import com.example.waitlist.exception.RequestRejectedException;
import com.example.waitlist.repository.LearnerDirectory;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Connects the offering's rules to learner records and turns refusals into clear errors. */
@Service
public class EnrollmentService {

    private static final Logger log = LoggerFactory.getLogger(EnrollmentService.class);

    private final OfferingProperties properties;
    private final LearnerDirectory learners;
    private final CourseOffering offering;
    private final MeterRegistry metrics;

    public EnrollmentService(OfferingProperties properties, LearnerDirectory learners, MeterRegistry metrics) {
        this.properties = properties;
        this.learners = learners;
        this.offering = new CourseOffering(properties.capacity(),
                learnerId -> learners.hasCompleted(learnerId, properties.prerequisite()));
        this.metrics = metrics;
        Gauge.builder("enrollment.seats.available", offering, o -> o.snapshot().availableSeats()).register(metrics);
        Gauge.builder("enrollment.waitlist.size", offering, o -> o.snapshot().waitlist().size()).register(metrics);
    }

    public EnrollResult enroll(String learnerId) {
        requireKnown(learnerId);
        EnrollResult result = offering.enroll(learnerId);
        record("enroll", learnerId, result.outcome().name(), result.promoted());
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
        record("drop", learnerId, result.dropped() ? "DROPPED" : Reason.NOT_ENROLLED.name(), result.promoted());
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

    private void record(String action, String learnerId, String outcome, List<String> promoted) {
        log.info("action={} learnerId={} outcome={} promoted={}", action, learnerId, outcome, promoted);
        metrics.counter("enrollment.requests", "action", action, "outcome", outcome).increment();
        metrics.counter("enrollment.promotions").increment(promoted.size());
    }

    private void requireKnown(String learnerId) {
        if (!learners.exists(learnerId)) {
            throw new RequestRejectedException(Reason.LEARNER_NOT_FOUND,
                    "Learner '%s' is not known.".formatted(learnerId));
        }
    }
}
