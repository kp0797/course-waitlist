package com.example.waitlist.repository;

import com.example.waitlist.config.OfferingProperties;
import java.io.InputStream;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** In-memory record of completed courses, loaded once at startup from the configured JSON file. */
@Component
public class LearnerDirectory {

    private final Map<String, Set<String>> completedCourses = new ConcurrentHashMap<>();

    @Autowired
    public LearnerDirectory(OfferingProperties properties, JsonMapper json) {
        this(read(properties.learnersFile(), json));
    }

    public LearnerDirectory(Map<String, Set<String>> completedCourses) {
        completedCourses.forEach(this::setCompletedCourses);
    }

    public boolean exists(String learnerId) {
        return completedCourses.containsKey(learnerId);
    }

    public boolean hasCompleted(String learnerId, String courseCode) {
        return completedCourses.getOrDefault(learnerId, Set.of()).contains(courseCode);
    }

    /** Replaces a learner's record, for example when a grade is corrected. Not exposed over HTTP. */
    public final void setCompletedCourses(String learnerId, Set<String> courseCodes) {
        completedCourses.put(learnerId, Set.copyOf(courseCodes));
    }

    private static Map<String, Set<String>> read(Resource file, JsonMapper json) {
        Map<String, Set<String>> records;
        try (InputStream input = file.getInputStream()) {
            records = json.readValue(input, new TypeReference<>() { });
        } catch (Exception exception) {
            throw new IllegalStateException("Cannot read learner records from " + file, exception);
        }
        if (records == null || records.isEmpty() || records.containsValue(null)) {
            throw new IllegalStateException(
                    "Learner records in " + file + " must list at least one learner, each with an array of courses");
        }
        return records;
    }
}
