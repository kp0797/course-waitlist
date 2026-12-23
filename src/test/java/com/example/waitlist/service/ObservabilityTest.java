package com.example.waitlist.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.waitlist.config.OfferingProperties;
import com.example.waitlist.repository.LearnerDirectory;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ObservabilityTest {

    private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

    @Test
    void metricsReflectRequestsPromotionsSeatsAndQueue() {
        Set<String> completed = Set.of("CS101");
        OfferingProperties properties = new OfferingProperties("CS201", "CS101", 1, null);
        LearnerDirectory learners = new LearnerDirectory(
                Map.of("ana", completed, "ben", completed, "cy", completed));
        EnrollmentService service = new EnrollmentService(properties, learners, metrics);

        assertThat(metrics.get("enrollment.seats.available").gauge().value()).isEqualTo(1);
        service.enroll("ana");
        service.enroll("ben");
        service.enroll("cy");
        service.drop("ana");

        assertThat(requests("enroll", "ENROLLED")).isEqualTo(1);
        assertThat(requests("enroll", "WAITLISTED")).isEqualTo(2);
        assertThat(requests("drop", "DROPPED")).isEqualTo(1);
        assertThat(metrics.get("enrollment.promotions").counter().count()).isEqualTo(1);
        assertThat(metrics.get("enrollment.seats.available").gauge().value()).isZero();
        assertThat(metrics.get("enrollment.waitlist.size").gauge().value()).isEqualTo(1);
    }

    private double requests(String action, String outcome) {
        return metrics.get("enrollment.requests").tags("action", action, "outcome", outcome).counter().count();
    }
}
