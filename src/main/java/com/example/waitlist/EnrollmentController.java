package com.example.waitlist;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class EnrollmentController {

    private static final String LEARNER_ID = "[A-Za-z0-9_-]{1,64}";
    private static final String LEARNER_ID_MESSAGE =
            "must be 1 to 64 letters, digits, hyphens or underscores";

    private final EnrollmentService service;
    private final OfferingProperties properties;

    public EnrollmentController(EnrollmentService service, OfferingProperties properties) {
        this.service = service;
        this.properties = properties;
    }

    @PostMapping("/enrollments")
    public ResponseEntity<EnrollResponse> enroll(@Valid @RequestBody EnrollRequest request) {
        EnrollResult result = service.enroll(request.learnerId());
        HttpStatus status = switch (result.outcome()) {
            case ENROLLED -> HttpStatus.CREATED;
            case WAITLISTED -> HttpStatus.ACCEPTED;
            default -> HttpStatus.OK;
        };
        return ResponseEntity.status(status)
                .body(new EnrollResponse(request.learnerId(), result.outcome(), result.waitlistPosition()));
    }

    @DeleteMapping("/enrollments/{learnerId}")
    public DropResponse drop(
            @PathVariable @Pattern(regexp = LEARNER_ID, message = LEARNER_ID_MESSAGE) String learnerId) {
        return new DropResponse(learnerId, "DROPPED", service.drop(learnerId).promoted());
    }

    @GetMapping("/offering")
    public OfferingResponse offering() {
        OfferingSnapshot snapshot = service.snapshot();
        return new OfferingResponse(properties.courseCode(), properties.prerequisite(), snapshot.capacity(),
                snapshot.availableSeats(), snapshot.enrolled(), snapshot.waitlist());
    }

    public record EnrollRequest(
            @NotNull @Pattern(regexp = LEARNER_ID, message = LEARNER_ID_MESSAGE) String learnerId) {
    }

    public record EnrollResponse(String learnerId, EnrollOutcome outcome, Integer waitlistPosition) {
    }

    public record DropResponse(String learnerId, String outcome, List<String> promotedLearnerIds) {
    }

    public record OfferingResponse(String courseCode, String prerequisite, int capacity, int availableSeats,
                                   List<String> enrolled, List<String> waitlist) {
    }
}
