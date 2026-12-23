package com.example.waitlist.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.example.waitlist.config.OfferingProperties;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import tools.jackson.databind.json.JsonMapper;

class LearnerDirectoryTest {

    @Test
    void loadsCompletedCoursesFromTheFile() {
        LearnerDirectory learners = load(json("{\"ana\": [\"CS101\"], \"eli\": []}"));

        assertThat(learners.hasCompleted("ana", "CS101")).isTrue();
        assertThat(learners.exists("eli")).isTrue();
        assertThat(learners.hasCompleted("eli", "CS101")).isFalse();
        assertThat(learners.exists("nobody")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not json", "null", "{}", "{\"ana\": null}"})
    void refusesUnusableFiles(String content) {
        assertThatThrownBy(() -> load(json(content)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("earner records");
    }

    @Test
    void refusesAMissingFile() {
        assertThatThrownBy(() -> load(new FileSystemResource("missing-learners.json")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("missing-learners.json");
    }

    private static LearnerDirectory load(Resource file) {
        return new LearnerDirectory(new OfferingProperties("CS201", "CS101", 1, file), new JsonMapper());
    }

    private static Resource json(String content) {
        return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8));
    }
}
