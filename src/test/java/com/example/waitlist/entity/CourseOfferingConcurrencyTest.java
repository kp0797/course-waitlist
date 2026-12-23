package com.example.waitlist.entity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.IntStream;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Timeout;

/** Releases many requests at the same instant; repeated because a race may not show on every run. */
@Timeout(60)
class CourseOfferingConcurrencyTest {

    private static final int CAPACITY = 10;
    private static final int LEARNERS = 100;

    private final CourseOffering offering = new CourseOffering(CAPACITY, learner -> true);

    @RepeatedTest(20)
    void simultaneousEnrollmentsNeverOversellSeats() throws Exception {
        List<EnrollResult> results = runTogether(learners(0, LEARNERS).stream()
                .map(learner -> (Callable<EnrollResult>) () -> offering.enroll(learner))
                .toList());

        assertThat(results).filteredOn(r -> r.outcome() == EnrollOutcome.ENROLLED).hasSize(CAPACITY);
        assertThat(results).filteredOn(r -> r.outcome() == EnrollOutcome.WAITLISTED)
                .extracting(EnrollResult::waitlistPosition)
                .containsExactlyInAnyOrderElementsOf(IntStream.rangeClosed(1, LEARNERS - CAPACITY).boxed().toList());
        assertEveryLearnerAppearsOnce(LEARNERS);
    }

    @RepeatedTest(20)
    void simultaneousDuplicatesCreateOneRecord() throws Exception {
        List<EnrollResult> results = runTogether(IntStream.range(0, LEARNERS)
                .mapToObj(i -> (Callable<EnrollResult>) () -> offering.enroll("same-learner"))
                .toList());

        assertThat(results).filteredOn(r -> r.outcome() == EnrollOutcome.ENROLLED).hasSize(1);
        assertThat(offering.snapshot().enrolled()).containsExactly("same-learner");
        assertThat(offering.snapshot().waitlist()).isEmpty();
    }

    @RepeatedTest(20)
    void simultaneousDuplicatesJoinAFullCourseWaitlistOnce() throws Exception {
        List<String> seated = learners(0, CAPACITY);
        seated.forEach(offering::enroll);

        List<EnrollResult> results = runTogether(Collections.nCopies(LEARNERS, () -> offering.enroll("same-learner")));

        assertThat(results).filteredOn(r -> r.outcome() == EnrollOutcome.WAITLISTED).hasSize(1);
        assertThat(results).filteredOn(r -> r.outcome() == EnrollOutcome.ALREADY_WAITLISTED).hasSize(LEARNERS - 1);
        assertThat(offering.snapshot().enrolled()).containsExactlyElementsOf(seated);
        assertThat(offering.snapshot().waitlist()).containsExactly("same-learner");
    }

    @RepeatedTest(20)
    void simultaneousRepeatedDropsPromoteOnlyOneLearner() throws Exception {
        List<String> everyone = learners(0, CAPACITY + 2);
        everyone.forEach(offering::enroll);

        List<DropResult> results = runTogether(Collections.nCopies(LEARNERS, () -> offering.drop(everyone.getFirst())));

        assertThat(results).filteredOn(DropResult::dropped).hasSize(1);
        assertThat(offering.snapshot().enrolled()).containsExactlyElementsOf(everyone.subList(1, CAPACITY + 1));
        assertThat(offering.snapshot().waitlist()).containsExactly(everyone.getLast());
    }

    @RepeatedTest(20)
    void simultaneousDropsAndEnrollmentsKeepSeatsFullAndQueueInOrder() throws Exception {
        List<String> seated = learners(0, CAPACITY);
        List<String> waiting = learners(CAPACITY, 50);
        seated.forEach(offering::enroll);
        waiting.forEach(offering::enroll);

        List<Callable<Object>> requests = new ArrayList<>();
        seated.forEach(learner -> requests.add(() -> offering.drop(learner)));
        learners(50, LEARNERS).forEach(learner -> requests.add(() -> offering.enroll(learner)));
        runTogether(requests);

        assertThat(offering.snapshot().enrolled()).containsExactlyElementsOf(waiting.subList(0, CAPACITY));
        assertThat(offering.snapshot().waitlist()).startsWith(waiting.subList(CAPACITY, waiting.size()).toArray(String[]::new));
        assertEveryLearnerAppearsOnce(LEARNERS - CAPACITY);
    }

    /** Everyone waiting is eligible, so a free seat would mean a drop was visible before its promotion. */
    @RepeatedTest(20)
    void readersNeverSeeADropWithoutItsPromotion() throws Exception {
        List<String> everyone = learners(0, 1000);
        List<String> dropping = everyone.subList(0, 900);
        everyone.forEach(offering::enroll);
        AtomicBoolean finished = new AtomicBoolean();

        List<Callable<Integer>> requests = new ArrayList<>(Collections.nCopies(4, () -> {
            int mostFreeSeats = 0;
            while (!finished.get()) {
                mostFreeSeats = Math.max(mostFreeSeats, offering.snapshot().availableSeats());
                Thread.yield(); // Let the drops take the lock too.
            }
            return mostFreeSeats;
        }));
        requests.add(() -> {
            try {
                dropping.forEach(offering::drop);
            } finally {
                finished.set(true);
            }
            return 0;
        });

        assertThat(runTogether(requests)).containsOnly(0);
        assertThat(offering.snapshot().enrolled()).containsExactlyElementsOf(everyone.subList(900, 900 + CAPACITY));
        assertThat(offering.snapshot().waitlist()).containsExactlyElementsOf(everyone.subList(900 + CAPACITY, 1000));
    }

    private void assertEveryLearnerAppearsOnce(int expectedTotal) {
        OfferingSnapshot snapshot = offering.snapshot();
        List<String> everyone = new ArrayList<>(snapshot.enrolled());
        everyone.addAll(snapshot.waitlist());
        assertThat(snapshot.enrolled()).hasSize(CAPACITY);
        assertThat(everyone).hasSize(expectedTotal).doesNotHaveDuplicates();
    }

    private static List<String> learners(int from, int to) {
        return IntStream.range(from, to).mapToObj(i -> "learner-" + i).toList();
    }

    private static <T> List<T> runTogether(List<Callable<T>> requests) throws Exception {
        CountDownLatch ready = new CountDownLatch(requests.size());
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService pool = Executors.newFixedThreadPool(requests.size())) {
            List<Future<T>> futures = requests.stream().map(request -> pool.submit(() -> {
                ready.countDown();
                start.await();
                return request.call();
            })).toList();
            ready.await();
            start.countDown();

            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(10, TimeUnit.SECONDS));
            }
            return results;
        }
    }
}
