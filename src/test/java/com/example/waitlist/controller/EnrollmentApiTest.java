package com.example.waitlist.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.waitlist.repository.LearnerDirectory;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Exercises the running application over HTTP, using the learners in test-learners.json. */
@SpringBootTest(properties = {"offering.capacity=1", "offering.learners-file=classpath:test-learners.json"})
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.BEFORE_EACH_TEST_METHOD)
class EnrollmentApiTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private LearnerDirectory learners;

    @Test
    void enrollsThenWaitlistsThenPromotesOnDrop() throws Exception {
        enroll("ana").andExpect(status().isCreated())
                .andExpect(jsonPath("$.outcome").value("ENROLLED"));
        enroll("ben").andExpect(status().isAccepted())
                .andExpect(jsonPath("$.outcome").value("WAITLISTED"))
                .andExpect(jsonPath("$.waitlistPosition").value(1));

        drop("ana").andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("DROPPED"))
                .andExpect(jsonPath("$.promotedLearnerIds", contains("ben")));

        mvc.perform(get("/api/offering")).andExpect(status().isOk())
                .andExpect(jsonPath("$.courseCode").value("CS201"))
                .andExpect(jsonPath("$.capacity").value(1))
                .andExpect(jsonPath("$.availableSeats").value(0))
                .andExpect(jsonPath("$.enrolled", contains("ben")))
                .andExpect(jsonPath("$.waitlist", empty()));
    }

    @Test
    void duplicateRequestsReportTheExistingRecord() throws Exception {
        enroll("ana");
        enroll("ben");

        enroll("ana").andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ALREADY_ENROLLED"));
        enroll("ben").andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("ALREADY_WAITLISTED"))
                .andExpect(jsonPath("$.waitlistPosition").value(1));

        expectOnlyAnaEnrolledAndBenWaiting();
    }

    @Test
    void learnerWithoutPrerequisiteIsRefused() throws Exception {
        expectProblem(enroll("eli"), 422, "PREREQUISITE_NOT_MET");

        mvc.perform(get("/api/offering")).andExpect(jsonPath("$.enrolled", empty()));
    }

    @Test
    void learnerWhoLosesThePrerequisiteWhileWaitingIsSkippedButKeepsTheirPlace() throws Exception {
        enroll("ana");
        enroll("ben");
        enroll("cy");
        learners.setCompletedCourses("ben", Set.of());

        drop("ana").andExpect(jsonPath("$.promotedLearnerIds", contains("cy")));

        mvc.perform(get("/api/offering")).andExpect(jsonPath("$.waitlist", contains("ben")));
    }

    @Test
    void invalidDropsAreExplainedAndChangeNothing() throws Exception {
        enroll("ana");
        enroll("ben");

        expectProblem(drop("ben"), 409, "NOT_ENROLLED");
        expectProblem(drop("cy"), 409, "NOT_ENROLLED");
        expectProblem(drop("nobody"), 404, "LEARNER_NOT_FOUND");
        expectProblem(drop("not valid!"), 400, "INVALID_REQUEST");

        expectOnlyAnaEnrolledAndBenWaiting();
    }

    @Test
    void repeatedDropIsRefused() throws Exception {
        enroll("ana");
        drop("ana").andExpect(status().isOk());

        expectProblem(drop("ana"), 409, "NOT_ENROLLED");
    }

    @Test
    void unknownLearnerCannotEnroll() throws Exception {
        expectProblem(enroll("nobody"), 404, "LEARNER_NOT_FOUND");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "{}", "not json", "{\"learnerId\":null}", "{\"learnerId\":\"\"}",
            "{\"learnerId\":\"  \"}", "{\"learnerId\":\"bad\\nid\"}"})
    void malformedEnrollRequestsAreRejected(String body) throws Exception {
        expectProblem(mvc.perform(post("/api/enrollments").contentType(MediaType.APPLICATION_JSON).content(body)),
                400, "INVALID_REQUEST");
    }

    @Test
    void invalidLearnerIdIsNamedInTheError() throws Exception {
        String expected = "learnerId must be 1 to 64 letters, digits, hyphens or underscores";

        enroll("not valid!").andExpect(jsonPath("$.detail").value(expected));
        drop("not valid!").andExpect(jsonPath("$.detail").value(expected));
    }

    private ResultActions enroll(String learnerId) throws Exception {
        return mvc.perform(post("/api/enrollments").contentType(MediaType.APPLICATION_JSON)
                .content("{\"learnerId\":\"%s\"}".formatted(learnerId)));
    }

    private ResultActions drop(String learnerId) throws Exception {
        return mvc.perform(delete("/api/enrollments/{learnerId}", learnerId));
    }

    private void expectOnlyAnaEnrolledAndBenWaiting() throws Exception {
        mvc.perform(get("/api/offering"))
                .andExpect(jsonPath("$.enrolled", contains("ana")))
                .andExpect(jsonPath("$.waitlist", contains("ben")));
    }

    private static void expectProblem(ResultActions response, int status, String code) throws Exception {
        response.andExpect(status().is(status))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }
}
