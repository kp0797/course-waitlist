package com.example.waitlist.controller;

import com.example.waitlist.config.OfferingProperties;
import com.example.waitlist.dto.DropResponse;
import com.example.waitlist.dto.EnrollRequest;
import com.example.waitlist.dto.EnrollResponse;
import com.example.waitlist.dto.OfferingResponse;
import com.example.waitlist.entity.EnrollResult;
import com.example.waitlist.entity.OfferingSnapshot;
import com.example.waitlist.service.EnrollmentService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Pattern;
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
            @PathVariable
            @Pattern(regexp = EnrollRequest.LEARNER_ID, message = EnrollRequest.LEARNER_ID_MESSAGE)
            String learnerId) {
        return new DropResponse(learnerId, "DROPPED", service.drop(learnerId).promoted());
    }

    @GetMapping("/offering")
    public OfferingResponse offering() {
        OfferingSnapshot snapshot = service.snapshot();
        return new OfferingResponse(properties.courseCode(), properties.prerequisite(), snapshot.capacity(),
                snapshot.availableSeats(), snapshot.enrolled(), snapshot.waitlist());
    }
}
