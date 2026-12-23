package com.example.waitlist;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** In-memory record of completed courses, loaded from configuration at startup. */
@Component
public class LearnerDirectory {

    private final Map<String, Set<String>> completedCourses;

    public LearnerDirectory(OfferingProperties properties) {
        this.completedCourses = new ConcurrentHashMap<>(properties.learners());
    }

    public boolean exists(String learnerId) {
        return completedCourses.containsKey(learnerId);
    }

    public boolean hasCompleted(String learnerId, String courseCode) {
        return completedCourses.getOrDefault(learnerId, Set.of()).contains(courseCode);
    }

    /** Replaces a learner's record, for example when a grade is corrected. Not exposed over HTTP. */
    public void setCompletedCourses(String learnerId, Set<String> courseCodes) {
        completedCourses.put(learnerId, Set.copyOf(courseCodes));
    }
}
