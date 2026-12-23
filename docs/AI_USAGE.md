# AI usage record

**Tool:** Claude Code (Claude Opus 5.6).

**What AI did:** under the candidate's direction, it proposed the plan and wrote the code, tests, CI workflow and
documentation. It also ran the checks under [Verification evidence](#verification-evidence). The candidate's own checks are recorded
separately under [Candidate's Independent Verification](#candidates-independent-verification).

## Prompts

These are the main prompts, not every message in the session. Prompts 1 and 2 are shown in a structured form written
afterwards for readability, followed by the original exactly as it was sent. Prompt 3 is exact. Prompts 4 to 6 were long, so
they are shortened here. No credentials or learner data were included, and the sample learners are invented.

### Prompt 1: plan and build the service

The assessment PDF was attached.

> **Role:** Act as a senior Java backend engineer.
>
> **Task:** Plan, then build, a Spring Boot service that handles enrollment, dropping and first-come, first-served
> waitlist promotion for one course offering, as described in the attached assessment.
>
> **Context:**
> - The readers are technical assessors and non-technical stakeholders.
> - If no starter project is supplied, use the brief's fallback: a small service with an in-memory store.
> - If the brief is unclear or something is missing, say so and state your assumption. Do not guess silently.
>
> **Constraints:**
> - Use Java and Spring Boot. Name any other technology needed and explain why.
> - Stay within the brief's scope and choose the simplest design that meets every acceptance criterion.
> - State one policy for waiting learners who become ineligible, and apply it everywhere.
> - Include observability without extra infrastructure.
> - Make small commits, each with one clear purpose.
>
> **Output:**
> 1. A short plan that maps each acceptance criterion to code and tests, for example:
>    `criterion | expected behavior | class | test`
> 2. Working, production-ready code, with tests for every case the brief lists.
> 3. A GitHub Actions workflow that runs the tests.
> 4. Documentation that any stakeholder can understand.

**Original prompt, as sent:**

> This is an assignment. Go through the whole assignment and make sure whatever is asked is completely there and we need to create in a way that it passes the evaluation and to not do over engineering. We need to make tests cases and documentation so that any stakeholder can understand it. Let's make a plan and then execute this. I want to use java and spring boot for this. Let me know which other tech stack is required and we can also include observability. Let's do small , meaningful commits and also make Git hub actions for test cases. Make it a production ready. Check carefully and make a production ready plan according to the plan attached.

**Response summary:** a plan for a Java 21 and Spring Boot service with an in-memory store, a skip-and-retain waitlist
policy, metrics, tests and CI, followed by the implementation in small commits.

### Prompt 2: move sample data out of the configuration

> **Task:** Remove the sample learners from `application.yml` and recommend where a production-ready service should keep
> this data.
>
> **Context:** The sample learners are currently part of the application's main configuration, so they would ship with it.
>
> **Constraints:** Stay within the brief: no new database or external integration.
>
> **Output:** A short explanation of the recommended approach.

**Original prompt, as sent:**

> I dont want the sample test data in yml . How would a orudction ready sample data would be kept in

**Response summary:** learner records moved to an external file with no default location. The sample file is used only for
local runs, and tests have their own copy.

### Prompt 3: organize the code

**Original prompt, as sent:**

> Please make the folder structure modularise by having controller, services, repository and entities, DTOs , configuration etc. Run a complete test after restructuring.

**Response summary:** classes were grouped into packages by role, with no change in behavior.

### Prompt 4: verify the implementation

> Independently verify the existing code without modifying it. Run the tests, check coverage, and introduce one deliberate
> defect in an isolated copy to see whether the tests detect it. Do not fabricate results.

**Response summary:** seven tests caught the defect. The review also found missing tests and a wrong Java version in this
record; both were fixed.

### Prompt 5: document the concurrency strategy

> Explain why `CourseOffering` is the consistency boundary, why its methods are synchronized, and how the design could
> evolve with PostgreSQL. Show the proposed changes before applying them.

**Response summary:** a new section in [DESIGN.md](DESIGN.md), applied after the candidate approved it.

### Prompt 6: map business rules to tests

> Identify the business invariants, the method enforcing each one, and the exact test verifying it. Propose focused tests
> for any gaps. Do not claim complete coverage without evidence.

**Response summary:** three undetected bugs were found, three tests were added, and an incorrect claim in
[DESIGN.md](DESIGN.md) was corrected.

## Suggestions and decisions

Decisions 1 to 7 and 10 were made by the AI tool while it worked. Decisions 8 and 9 were made by the candidate.

| # | Suggestion | Decision | Reason | Informed |
|---|---|---|---|---|
| 1 | In-memory store with one lock | Accepted | The brief rules out a new database. One lock makes a drop and its promotion a single step, so two requests cannot take the same seat | [CourseOffering](../src/main/java/com/example/waitlist/entity/CourseOffering.java) |
| 2 | Skip ineligible waiting learners but keep their place | Accepted | Removing them would punish a temporary record error. Waiting for them would block everyone behind while a seat sits empty | [CourseOffering](../src/main/java/com/example/waitlist/entity/CourseOffering.java), [DESIGN.md](DESIGN.md) |
| 3 | Fill seats only from the queue, even for newcomers | Accepted | A seat can be open while a skipped learner waits. Without this rule, a newcomer could overtake that learner once they are eligible again | [CourseOffering](../src/main/java/com/example/waitlist/entity/CourseOffering.java) |
| 4 | Spring's default validation errors | Edited | They did not say what was wrong with the learner id, and the brief asks for clear results | [ApiExceptionHandler](../src/main/java/com/example/waitlist/exception/ApiExceptionHandler.java) |
| 5 | Endpoint to edit completed courses, to demonstrate the policy | Rejected | There is no login, so anyone could make themselves eligible. Tests demonstrate the policy instead | [LearnerDirectory](../src/main/java/com/example/waitlist/repository/LearnerDirectory.java), [EnrollmentApiTest](../src/test/java/com/example/waitlist/controller/EnrollmentApiTest.java) |
| 6 | Let waiting learners leave the waitlist | Rejected | The brief only covers dropping a seat; recorded as a limitation | [README.md](../README.md) |
| 7 | Database, Docker, Grafana, Swagger UI | Rejected | Excluded by the brief, or unnecessary infrastructure | [pom.xml](../pom.xml) |
| 8 | Sample learners inside `application.yml` | Rejected by the candidate | Sample data does not belong in production configuration; replaced by an external file | [LearnerDirectory](../src/main/java/com/example/waitlist/repository/LearnerDirectory.java), [application.yml](../src/main/resources/application.yml), [sample-data](../sample-data/learners.json) |
| 9 | All classes in one package | Edited at the candidate's direction | Grouping by role makes the code easier to navigate. Behavior did not change | [Source packages](../src/main/java/com/example/waitlist) |
| 10 | The first version of the test suite | Edited | Two later checks found six untested cases, described under [Negative testing](#negative-testing-and-defect-detection) | [CourseOfferingTest](../src/test/java/com/example/waitlist/entity/CourseOfferingTest.java), [CourseOfferingConcurrencyTest](../src/test/java/com/example/waitlist/entity/CourseOfferingConcurrencyTest.java) |

## Verification evidence

**The AI tool ran everything in this section.** Unless noted, results are from Java 21 and the current code.

### Test execution

| Verification activity | Command executed | Actual result |
|---|---|---|
| Full build and tests | `./mvnw clean verify` | 164 run, 0 failures, 0 errors, 0 skipped, build success |
| Concurrency tests alone | `./mvnw test -Dtest=CourseOfferingConcurrencyTest` | 120 run, 0 failures, 0 errors, 0 skipped, build success |
| Same build on GitHub Actions | `./mvnw -B verify` | 164 run, 0 failures, 0 errors, 0 skipped, build success |
| Packaged application over HTTP | `java -jar target/course-waitlist-1.0.0.jar --spring.profiles.active=local`, then `curl` | Enroll, waitlist, repeat, refusal, drop, promotion and repeated drop all matched the design |
| Start without a learner file | `java -jar target/course-waitlist-1.0.0.jar` | Refused to start, as intended |

The 120 concurrency tests are six scenarios repeated 20 times each, because a race may not appear on every run.

The suite grew with the code: 94 tests at first, 101 after learner records moved to a file, then 142 and 164 as
the gaps below were filled. Early checks ran on JDK 24 and were repeated on Java 21. An earlier version of this record named the wrong JDK for
those checks; that has been corrected.

### Negative testing and defect detection

To find out whether the tests catch real mistakes, thirteen bugs were introduced into [CourseOffering](../src/main/java/com/example/waitlist/entity/CourseOffering.java), one at a time and only in
temporary copies. The current suite failed for every one:

| Bug introduced | Failing tests (of 164) | One test that detects it |
|---|---|---|
| Allow one learner over capacity | 119 | `simultaneousEnrollmentsNeverOversellSeats` |
| Stop at an ineligible learner instead of skipping | 4 | `skipsIneligibleLearnerAtTheFrontAndPromotesTheNextEligibleOne` |
| Remove an ineligible learner instead of keeping their place | 8 | `newcomerCannotOvertakeAWaitingLearnerWhoBecameEligible` |
| Ineligible waiting learner loses their place by asking again | 1 | `ineligibleWaitingLearnerWhoAsksAgainKeepsTheirPlace` |
| Promote without checking the prerequisite | 8 | `ineligibleWaitingLearnerDoesNotBlockAnEligibleNewcomer` |
| Refuse an enrolled learner who loses the prerequisite | 1 | `enrolledLearnerWhoLosesThePrerequisiteKeepsTheirSeat` |
| Drop without promoting | 48 | `simultaneousRepeatedDropsPromoteOnlyOneLearner` |
| Promote only one learner per request | 1 | `oneDropFillsEveryOpenSeatOnceWaitingLearnersAreEligibleAgain` |
| Repeated request moves the learner to the back | 1 | `repeatRequestFromWaitingLearnerKeepsTheirOriginalPlace` |
| Waitlist not in arrival order | 89 | `simultaneousDropsAndEnrollmentsKeepSeatsFullAndQueueInOrder` |
| Newcomer overtakes the queue | 1 | `newcomerCannotOvertakeAWaitingLearnerWhoBecameEligible` |
| Release the lock between a drop and its promotion | 4 to 6 in three runs | `readersNeverSeeADropWithoutItsPromotion` |
| Remove the lock | 53 (varies by run) | `simultaneousDuplicatesCreateOneRecord` |

**Before, during and after one experiment.** At the candidate's request, the AI tool repeated the "promote without checking
the prerequisite" bug in a separate copy. The candidate ran the first step; the AI tool ran the other two.

| Step | Command executed | Actual result |
|---|---|---|
| Original code | `./mvnw test -Dtest=CourseOfferingTest` | 21 run, 0 failures, build success |
| Prerequisite check removed from `fillOpenSeats` | `./mvnw test -Dtest=CourseOfferingTest` | 21 run, 7 failures, build failure. `skipsIneligibleLearnerAtTheFrontAndPromotesTheNextEligibleOne` was among them |
| Original code restored | `./mvnw clean verify` | 164 run, 0 failures, build success |

**Gaps found in the AI-written tests.** Checks found bugs that every existing test missed:

- The first check found that promoting only one learner per request went unnoticed. It also found no test for simultaneous
  duplicates when the course is full, or for simultaneous repeated drops.
- The second check found three more unnoticed bugs: releasing the lock between a drop and its promotion, losing a place by
  asking again while ineligible, and refusing an enrolled learner who loses the prerequisite. It also led to a correction
  in `DESIGN.md`, which had overstated what the first of these would cause.

The application already handled all six cases correctly, so only tests were added.

## Candidate's Independent Verification

The results in the previous section came from the AI tool, so the candidate also ran the tests and read the files listed
below. The AI tool drafted the wording of the review notes, and the candidate confirmed them after reading the files.

### Code review checklist

| File | Points to check | Reviewed, with notes |
|---|---|---|
| [CourseOffering](../src/main/java/com/example/waitlist/entity/CourseOffering.java) | Capacity is never exceeded; every public method is locked; skipped learners keep their place | Yes. All public methods are synchronized, and seats are only given out while there is capacity. Skipped learners stay in the queue |
| [EnrollmentService](../src/main/java/com/example/waitlist/service/EnrollmentService.java) | Unknown learners are refused first; refusals give a clear reason; every outcome is logged and counted | Yes. Unknown learners are refused first. It coordinates, logs and counts, but makes no seat decisions |
| [LearnerDirectory](../src/main/java/com/example/waitlist/repository/LearnerDirectory.java) | Missing or unusable files stop startup; there is no built-in sample data | Yes. A missing or invalid file stops startup. Small gap: badly formatted learner ids in the file are not rejected |
| [CourseOfferingTest](../src/test/java/com/example/waitlist/entity/CourseOfferingTest.java) | Each rule in the brief has a test that checks the final state, not only the response | Yes. The rule tests check the final lists, not only the returned result |
| [CourseOfferingConcurrencyTest](../src/test/java/com/example/waitlist/entity/CourseOfferingConcurrencyTest.java) | Requests really start together; tests check for oversold seats, duplicates and queue order | Yes. Requests are released together and repeated 20 times. A rare race could still be missed |

### Candidate's test runs

| Verification activity | Command executed | Actual result |
|---|---|---|
| Java version used | `./mvnw -version` | Java 21.0.12.1, Maven 3.9.12 |
| Full build and tests | `./mvnw clean verify` | 164 run, 0 failures, 0 errors, 0 skipped, build success |
| Concurrency tests alone | `./mvnw test -Dtest=CourseOfferingConcurrencyTest` | 120 run, 0 failures, 0 errors, 0 skipped, build success |
| README examples | `./mvnw spring-boot:run`, then the `curl` commands in [README.md](../README.md) | The candidate started the application and the AI tool ran the commands. All seven results matched the README |
| Negative experiment: remove the prerequisite check from `fillOpenSeats`, then restore it | `./mvnw test -Dtest=CourseOfferingTest` with the bug, then `./mvnw clean verify` after `git restore` | Performed by the candidate, using commands suggested by the AI tool. With the bug: 21 run, 7 failures, build failure; `skipsIneligibleLearnerAtTheFrontAndPromotesTheNextEligibleOne` expected `cy` but got the ineligible `ben`. Restored: 164 run, 0 failures, build success |

### Engineering decisions reviewed

The reasoning is documented in [DESIGN.md](DESIGN.md). The last column is for the candidate's own judgment.

| Decision | Main tradeoff | Candidate's assessment |
|---|---|---|
| Skip and retain ineligible waiting learners | Fair to the learner, but a seat can stay open if nobody waiting is eligible | Agree. It is fair to the learner and does not block the queue |
| Fill seats only from the queue | Prevents overtaking, but a newcomer may wait even when a seat looked free | Agree. A newcomer cannot overtake someone already waiting |
| One lock around in-memory state | Simple and correct for one running copy, but not for several | Agree for one running copy. Several copies would need a database |
| Learner records in an external file | No sample data in production, but changes need a restart | Agree. The candidate asked for sample data to be kept out of the configuration |
| Repeated enroll succeeds; repeated drop is an error | Clear results, but the two operations behave differently | Agree. The learner is already enrolled or waiting, but a second drop has nothing to act on |

**Changes made or suggestions rejected after this review:** none after this review. Earlier changes directed by the candidate are decisions 8 and 9 above.
