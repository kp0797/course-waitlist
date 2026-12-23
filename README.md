# Course Waitlist

A small service that manages seats for **one course offering**. Learners enroll, drop, and wait in line
when the course is full. When a seat opens, the learner who has waited longest and still qualifies gets it.

## The rules in plain language

| Situation | What happens |
|---|---|
| A seat is free and the learner has completed the prerequisite | They are enrolled |
| The course is full and the learner has completed the prerequisite | They join the end of the waitlist |
| The learner has not completed the prerequisite | They are refused, and do not join the waitlist |
| An enrolled or waiting learner asks again | Nothing changes; they are told their current status |
| An enrolled learner drops | The earliest eligible waiting learner gets the seat |
| A waiting learner no longer meets the prerequisite when a seat opens | They are **skipped but keep their place**, and are considered again next time |
| A learner drops twice, or drops without a seat | They get a clear error and nothing changes |
| A learner drops and later requests enrollment again | They can re-enroll if they still meet the prerequisite; if the course is full, they join the end of the waitlist |

"A learner may enroll only once" means one active enrollment or waitlist entry at a time, not one enrollment request for
the lifetime of the offering.

## Run it

**Requirement: JDK 21.** This is the only Java version the project supports and is tested on. Maven is
downloaded by the included wrapper. On Windows, use `mvnw.cmd`.

```bash
./mvnw spring-boot:run
```

The service starts on <http://localhost:8080> with 2 seats and five sample learners. `ana`, `ben`, `cy` and
`dee` have completed the prerequisite; `eli` has not. This command turns on the `local` profile, which reads them from
[sample-data/learners.json](sample-data/learners.json). Seats and course codes are set in
[application.yml](src/main/resources/application.yml).

### Run the packaged application

Sample learners are not included in the packaged application. Give it the location of your own learner file, in the same
format as the sample. It will not start if the file is missing or unusable.

```bash
./mvnw package
OFFERING_LEARNERSFILE=file:/path/to/learners.json java -jar target/course-waitlist-1.0.0.jar
```

### Try it

```bash
# Fill both seats, then join the waitlist
curl -X POST localhost:8080/api/enrollments -H 'Content-Type: application/json' -d '{"learnerId":"ana"}'
curl -X POST localhost:8080/api/enrollments -H 'Content-Type: application/json' -d '{"learnerId":"ben"}'
curl -X POST localhost:8080/api/enrollments -H 'Content-Type: application/json' -d '{"learnerId":"cy"}'

# Refused: prerequisite not completed
curl -X POST localhost:8080/api/enrollments -H 'Content-Type: application/json' -d '{"learnerId":"eli"}'

# Ana drops, so Cy is promoted. Repeating the drop returns a clear error.
curl -X DELETE localhost:8080/api/enrollments/ana
curl -X DELETE localhost:8080/api/enrollments/ana

# See the seats and the waitlist
curl localhost:8080/api/offering
```

## Run the tests

```bash
./mvnw verify
```

To run one group: `./mvnw test -Dtest=CourseOfferingConcurrencyTest`.

[GitHub Actions](.github/workflows/ci.yml) is set up to run the same command on Java 21 for every pull
request and every push to `main`.

## Where each acceptance criterion is met

Rules are in [CourseOffering](src/main/java/com/example/waitlist/entity/CourseOffering.java). Tests are in
[CourseOfferingTest](src/test/java/com/example/waitlist/entity/CourseOfferingTest.java) unless another file is named.

| # | Criterion | Evidence |
|---|---|---|
| 1 | Enroll when a seat is free and the prerequisite is met | `eligibleLearnerGetsAnAvailableSeat` |
| 2 | Join the waitlist once; no duplicates | `eligibleLearnersJoinTheWaitlistInOrderWhenFull`, `repeatRequestFromEnrolledLearnerChangesNothing`, `repeatRequestFromWaitingLearnerKeepsTheirOriginalPlace` |
| 3 | A drop promotes the earliest eligible learner | `promotesWaitingLearnersInArrivalOrder` |
| 4 | Ineligible learners are never enrolled or promoted; one consistent policy | `learnerWithoutPrerequisite…` tests and the `SkipAndRetain` group |
| 5 | Invalid requests and repeated drops are clear and harmless | `repeatedDropChangesNothingAndDoesNotPromoteAgain`, and the HTTP checks in [EnrollmentApiTest](src/test/java/com/example/waitlist/controller/EnrollmentApiTest.java) |
| 6 | Required test coverage, including concurrency | All of the above and [CourseOfferingConcurrencyTest](src/test/java/com/example/waitlist/entity/CourseOfferingConcurrencyTest.java) |
| 7 | Record of AI use | [AI usage record](docs/AI_USAGE.md) |

## Monitoring

| Address | Purpose |
|---|---|
| `/actuator/health` | Is the service up? |
| `/actuator/prometheus` | Metrics for Prometheus: free seats, waitlist size, promotions, and requests by outcome |
| `/actuator/metrics` | The same metrics as browsable JSON |

Every enroll or drop request from a known learner writes one log line with its outcome and any promotions. For
JSON logs, set the environment variable `LOGGING_STRUCTURED_FORMAT_CONSOLE=ecs`.

## Limitations and follow-up risks

- **Data is lost on restart, and only one copy of the service can run.** Seats and waitlist live in memory. Running
  several copies would need a shared database with transactions.
- **Learner records are read once, at startup.** Changes to the file need a restart, which also clears seats and the
  waitlist. A real deployment would read from the student-records system instead.
- **There is no login.** Anyone who can reach the service can enroll or drop any learner, list learner ids, and read
  the metrics. Put it behind authentication before real use.
- **A waiting learner cannot leave the waitlist.** The brief only covers dropping a seat. They could be promoted
  into a seat they no longer want.
- **Regaining eligibility does not promote a learner immediately.** It takes effect at the next drop, or the next
  request from an eligible learner without a seat.
- **An enrolled learner keeps their seat if they later lose the prerequisite.** Removing them is outside the brief.
- **Promoted learners are not notified.** Promotion appears in the drop response, the log and the metrics.
- **Learner ids appear in logs.** Use ids that are not personal data, or restrict access to the logs.

## More detail

- [Design specification](docs/DESIGN.md)
- [AI usage record](docs/AI_USAGE.md)
