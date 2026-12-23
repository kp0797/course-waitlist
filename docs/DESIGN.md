# Design specification

## Scope

The service handles enrollment, dropping and waitlist promotion for one offering. No starter project was supplied, so
it uses the brief's fallback: a small service with an in-memory store. A frontend, course catalog, login, database and
deployment are excluded by the brief.

## Architecture

This is one Spring Boot application. Solid arrows are direct calls or use; dotted arrows are error paths.

```mermaid
flowchart TD
    Client([Client])

    subgraph Spring["Managed by Spring"]
        Controller["EnrollmentController<br/>HTTP endpoints"]
        Service["EnrollmentService<br/>coordination, logs, metrics"]
        Directory["LearnerDirectory<br/>completed courses"]
        Errors["ApiExceptionHandler<br/>errors to HTTP responses"]
    end

    subgraph Plain["Plain Java, no Spring"]
        DTOs["DTOs<br/>request and response bodies"]
        Offering["CourseOffering<br/>seats, waitlist, lock, rules"]
    end

    Client -->|"HTTP and JSON"| Controller
    Controller -->|"reads and builds"| DTOs
    Controller -->|"calls"| Service
    Service -->|"looks up learners"| Directory
    Service -->|"creates with a predicate, then calls"| Offering
    Controller -.->|"invalid input"| Errors
    Service -.->|"RequestRejectedException"| Errors
    Errors -.->|"problem details"| Client
```

**`CourseOffering` does not depend on `LearnerDirectory`.** Its constructor takes a capacity and a
`Predicate<String>` that answers "does this learner meet the prerequisite?". `EnrollmentService` supplies that predicate:

```java
new CourseOffering(properties.capacity(),
        learnerId -> learners.hasCompleted(learnerId, properties.prerequisite()));
```

`CourseOffering` calls the predicate without knowing where the answer comes from. Tests pass in a simple rule instead.

### Components

| Component | Package | Responsibility |
|---|---|---|
| [EnrollmentController](../src/main/java/com/example/waitlist/controller/EnrollmentController.java) | `controller` | Validates the learner id format, calls the service, and chooses the success status code |
| [DTOs](../src/main/java/com/example/waitlist/dto) | `dto` | `EnrollRequest`, `EnrollResponse`, `DropResponse` and `OfferingResponse` define the JSON sent and received |
| [EnrollmentService](../src/main/java/com/example/waitlist/service/EnrollmentService.java) | `service` | Coordinates each request, as described below |
| [CourseOffering](../src/main/java/com/example/waitlist/entity/CourseOffering.java) | `entity` | Owns the seats, the waitlist and the lock, and applies every enrollment, drop and promotion rule |
| [LearnerDirectory](../src/main/java/com/example/waitlist/repository/LearnerDirectory.java) | `repository` | Loads learner records at startup; answers whether a learner exists and has completed a course |
| [Exception handling](../src/main/java/com/example/waitlist/exception) | `exception` | `RequestRejectedException` carries the reason for a refusal; `ApiExceptionHandler` turns it, and invalid input, into an error response |
| [OfferingProperties](../src/main/java/com/example/waitlist/config/OfferingProperties.java) | `config` | Validated settings: course codes, capacity and learner file. Used by the controller, service and directory; left out of the diagram for clarity |

The `entity` package also holds the small result types that `CourseOffering` returns. These are plain in-memory objects,
not database entities, because the brief rules out a database. The tests follow the same package layout.

### Why the rules live in `CourseOffering`

- **The rules share the same data.** Capacity, duplicates, queue order and promotion all depend on the seats and waitlist
  together. Keeping them in one class means no other code can change one without the other.
- **One lock protects all of it.** A drop and its promotion happen as one step.
- **There is one route to a seat.** Enrolling and dropping both use the same private method, `fillOpenSeats`, so the
  promotion policy cannot differ between them.
- **The rules can be tested alone,** without starting Spring or sending HTTP requests.

### What `EnrollmentService` coordinates

For each enroll or drop request, the service:

1. refuses learners who are not in `LearnerDirectory`;
2. calls `CourseOffering`, which decides the outcome;
3. writes one log line and updates the metrics;
4. returns the result, or throws `RequestRejectedException` if the request was refused.

It makes no seat or waitlist decisions itself.

## Request flows

In both diagrams, "Predicate" is the function `EnrollmentService` gave to `CourseOffering`. It looks up the learner in
`LearnerDirectory`.

### Enrollment

```mermaid
sequenceDiagram
    actor Client
    participant Controller as EnrollmentController
    participant Service as EnrollmentService
    participant Offering as CourseOffering
    participant Predicate

    Client->>Controller: POST /api/enrollments
    Note over Controller: Invalid id: 400
    Controller->>Service: enroll(learnerId)
    Note over Service: Unknown learner: 404
    Service->>Offering: enroll(learnerId)
    Note over Offering: Holds the lock until it returns
    alt Already enrolled
        Offering-->>Service: ALREADY_ENROLLED
    else Not enrolled
        Offering->>Predicate: Does the learner qualify?
        Predicate-->>Offering: yes or no
        alt No
            Offering-->>Service: PREREQUISITE_NOT_MET, or ALREADY_WAITLISTED if waiting
        else Yes
            Note over Offering: Join the queue, or keep the existing place
            loop While a seat is open and learners remain in the queue
                Offering->>Predicate: Does the next learner qualify?
                Predicate-->>Offering: yes: give seat, no: skip and keep place
            end
            Offering-->>Service: ENROLLED, WAITLISTED or ALREADY_WAITLISTED
        end
    end
    Note over Service: Log and count the outcome
    Service-->>Controller: Result, or refusal if prerequisite not met
    Controller-->>Client: 201, 202 or 200 (422 if refused)
```

### Drop and promotion

```mermaid
sequenceDiagram
    actor Client
    participant Controller as EnrollmentController
    participant Service as EnrollmentService
    participant Offering as CourseOffering
    participant Predicate

    Client->>Controller: DELETE /api/enrollments/{learnerId}
    Note over Controller: Invalid id: 400
    Controller->>Service: drop(learnerId)
    Note over Service: Unknown learner: 404
    Service->>Offering: drop(learnerId)
    Note over Offering: Holds the lock until it returns
    alt Learner holds no seat
        Offering-->>Service: Not dropped, nothing changed
    else Learner holds a seat
        Note over Offering: Remove the learner from their seat
        loop While a seat is open and learners remain in the queue
            Offering->>Predicate: Does the next learner qualify?
            Predicate-->>Offering: yes: give seat, no: skip and keep place
        end
        Offering-->>Service: Dropped, with promoted learners
    end
    Note over Service: Log and count the outcome
    Service-->>Controller: Result, or refusal if no seat was held
    Controller-->>Client: 200 with promoted learners (409 if refused)
```

`ApiExceptionHandler` produces the error responses (400, 404, 409 and 422).

### Where the prerequisite is checked

| When | Where | If the learner does not qualify |
|---|---|---|
| Asking to enroll | `CourseOffering.enroll` | A new learner is refused; a waiting learner keeps their place |
| Being considered for a seat | `CourseOffering.fillOpenSeats`, used by both enroll and drop | Skipped, but keeps their place |

Both use the same predicate, so the rule cannot differ between enrollment and promotion.

## Data

| Data | Held as | Notes |
|---|---|---|
| Enrolled learners | Insertion-ordered set | A set cannot hold a learner twice |
| Waitlist | Insertion-ordered set | Iteration order is arrival order; re-adding a learner keeps their place |
| Completed courses | Map of learner id to course codes | Read at startup from an external JSON file; stands in for a student-records system |

## Business Invariants and Verification Strategy

All rules are enforced in [CourseOffering](../src/main/java/com/example/waitlist/entity/CourseOffering.java).
"Verified" means that the named tests pass and that they failed when a matching bug was added to a temporary copy.

| Business invariant | Implementation location | Test method | Verification status |
|---|---|---|---|
| 1. Enrolled learners never exceed capacity | `fillOpenSeats`, the only code that gives out seats | `eligibleLearnersJoinTheWaitlistInOrderWhenFull` | Verified |
| 2. A learner has at most one active entry | `enroll`; both collections are sets, and promotion removes the learner from the waitlist | `repeatRequestFromEnrolledLearnerChangesNothing`, `repeatRequestFromWaitingLearnerKeepsTheirOriginalPlace` | Verified |
| 3. Promotion is first come, first served | `fillOpenSeats`, which reads the waitlist in arrival order | `promotesWaitingLearnersInArrivalOrder`, `newcomerCannotOvertakeAWaitingLearnerWhoBecameEligible` | Verified |
| 4. Nobody receives a seat while ineligible | `enroll` and `fillOpenSeats`, using the same predicate | `learnerWithoutPrerequisiteIsRefusedWhenSeatsAreOpen`, `seatStaysOpenWhenNobodyWaitingIsEligible` | Verified |
| 5. Ineligible waiting learners are skipped but keep their place | `fillOpenSeats`, and `enroll` when they ask again | `skipsIneligibleLearnerAtTheFrontAndPromotesTheNextEligibleOne`, `skippedLearnerIsPromotedFirstOnceEligibleAgain`, `ineligibleWaitingLearnerWhoAsksAgainKeepsTheirPlace` | Verified |
| 6. A drop frees a seat | `drop` | `opensASeatWhenNobodyIsWaiting` | Verified |
| 7. A drop and its promotions are one step | `drop`, which holds the lock throughout | `readersNeverSeeADropWithoutItsPromotion` ᶜ | Verified by repetition |
| 8. Refused requests, including repeated drops, change nothing | `drop` and `enroll`, which return before changing any state | `repeatedDropChangesNothingAndDoesNotPromoteAgain`, `waitingLearnerHoldsNoSeatToDrop`, `simultaneousRepeatedDropsPromoteOnlyOneLearner` ᶜ | Verified |
| 9. Simultaneous requests never exceed capacity | The lock on `enroll` and `drop` | `simultaneousEnrollmentsNeverOversellSeats` ᶜ | Verified by repetition |

Tests marked ᶜ are in
[CourseOfferingConcurrencyTest](../src/test/java/com/example/waitlist/entity/CourseOfferingConcurrencyTest.java). The
others are in [CourseOfferingTest](../src/test/java/com/example/waitlist/entity/CourseOfferingTest.java).

A learner who loses the prerequisite after enrolling keeps their seat. This is deliberate, and is covered by
`enrolledLearnerWhoLosesThePrerequisiteKeepsTheirSeat`.

### What the tests assert

- **Rule tests** check the result, then the exact contents and order of the enrolled list and waitlist. The only exception
  is the test that rejects an invalid capacity, which has no state to check.
- **Concurrency tests** release requests together, then check the final lists. `readersNeverSeeADropWithoutItsPromotion`
  also reads the state continuously during 900 drops and expects never to see a free seat.
- **HTTP tests** in [EnrollmentApiTest](../src/test/java/com/example/waitlist/controller/EnrollmentApiTest.java) check
  status codes and error codes. The enrollment, duplicate, prerequisite, skipping and invalid-drop tests also read the
  state back through `GET /api/offering`.

### Remaining gaps

- Four HTTP tests check only the response: `repeatedDropIsRefused`, `unknownLearnerCannotEnroll`,
  `malformedEnrollRequestsAreRejected` and `invalidLearnerIdIsNamedInTheError`. The rule tests cover the state after a
  repeated drop. The other requests are refused before they reach `CourseOffering`.
- No test changes a learner's eligibility while other requests are running.
- Simultaneous requests are tested on `CourseOffering` directly, not over HTTP.
- A concurrency test can miss a race on any single run, so each scenario is repeated 20 times.
- Refusing to start with an invalid capacity or no learner file setting was checked by hand, not by an automated test.

## Prerequisite and waitlist policy

**Prerequisite.** A learner must have completed one configured course (`CS101` for `CS201`). This is checked when they
ask to enroll and again when a seat could be given to them, because a record can be corrected in between.

**Ineligible while waiting: skip and retain.** A waiting learner who no longer qualifies is passed over, keeps their
place, and is considered again the next time seats are filled. An ineligible learner who is not yet waiting is refused.

| Alternative | Why it was not chosen |
|---|---|
| Remove the learner | A temporary record error would cost them their place |
| Wait for the learner at the front | One ineligible learner would block everyone behind them while a seat sits empty |

**Enrolling again after dropping.** The brief says a learner may enroll only once. This is read as one active entry, not
one enrollment ever. A learner can have only one active enrollment or waitlist entry at a time. After dropping an
enrollment, the learner may submit a new enrollment request, provided they still satisfy the prerequisite. If the course
is full, they join the end of the waitlist. This is covered by `droppedLearnerRejoinsAtTheBackOfTheQueue`.

**One route to a seat.** An eligible learner is always added to the waitlist first, and then open seats are filled from
the front. When a seat is free and nobody eligible is ahead, they are enrolled within the same request.

This matters when a seat is open because everyone waiting was ineligible. If one of them qualifies again, a newcomer's
request gives the seat to that learner first, and the newcomer waits.

## API

| Request | Result | Status |
|---|---|---|
| `POST /api/enrollments` with `{"learnerId":"ana"}` | `ENROLLED` | 201 |
| | `WAITLISTED`, with `waitlistPosition` | 202 |
| | `ALREADY_ENROLLED` or `ALREADY_WAITLISTED` | 200 |
| | `PREREQUISITE_NOT_MET` | 422 |
| `DELETE /api/enrollments/{learnerId}` | `DROPPED`, with `promotedLearnerIds` | 200 |
| | `NOT_ENROLLED` (repeated drop, or no seat held) | 409 |
| `GET /api/offering` | Capacity, free seats, enrolled learners and waitlist | 200 |
| Enroll or drop, unknown learner | `LEARNER_NOT_FOUND` | 404 |
| Any malformed request | `INVALID_REQUEST` | 4xx, usually 400 |

Refusals use the standard problem-details format (RFC 9457), with a readable `detail` and a stable `code`:

```json
{
  "title": "Conflict",
  "status": 409,
  "detail": "Learner 'ana' does not hold a seat in CS201, so there is nothing to drop.",
  "code": "NOT_ENROLLED"
}
```

Learner ids are case-sensitive: 1 to 64 letters, digits, hyphens or underscores. Restricting them also stops a request
from injecting false lines into the log.

`promotedLearnerIds` is a list because one drop can fill several seats, if earlier seats stayed open while everyone
waiting was ineligible.

## Learner records

`offering.learners-file` gives the location of a JSON file of learner ids and completed courses. It has no default, so
the application refuses to start without one instead of silently using sample data. The sample file is outside the
packaged application and is only used by the `local` profile; tests have their own copy.

In a full product these records would come from the student-records system. Only `LearnerDirectory` would need to change,
along with the locking consideration described below.

## Consistency Boundary and Concurrency Strategy

### The boundary

`CourseOffering` is the consistency boundary: every rule that must always hold can be checked and enforced inside this
one object. `EnrollmentService` creates a single instance and keeps it private, so nothing else can change its state.

| State | Field | Can it change? |
|---|---|---|
| Enrolled learners | `enrolled`, a `LinkedHashSet` | Yes, only while holding the lock |
| Waitlist | `waitlist`, a `LinkedHashSet` in arrival order | Yes, only while holding the lock |
| Capacity | `capacity`, a `final int` | No, fixed at startup |

These belong together because the rules span them: enrolled learners must not exceed capacity, and nobody may be both
enrolled and waiting. `snapshot()` returns copies, so callers cannot change the originals.

Learner records are outside the boundary. `CourseOffering` only asks its predicate whether a learner qualifies at that
moment.

### Why the methods are synchronized

Spring handles requests on several threads, and they all share the same `CourseOffering`. `enroll`, `drop` and `snapshot`
are `synchronized`, so only one of them runs at a time, and each sees the completed result of the previous one.

**Checking capacity and adding a learner must be one step.** Without the lock, with one seat left:

| Step | Request A | Request B |
|---|---|---|
| 1 | Sees 1 free seat | |
| 2 | | Sees 1 free seat |
| 3 | Adds Ana | |
| 4 | | Adds Ben: the course is now over capacity |

**Dropping and promoting must be one step.** If the lock were released after the learner was removed but before
promotion, others could see a free seat while eligible learners are still waiting. Another request could also fill the
seat first, so the drop response would not say who was promoted. Queue order would still hold, because every request
fills seats from the front of the queue.

### Why concurrent collections are not enough

`ConcurrentHashMap` makes each individual operation safe, not a sequence of them. Promotion reads the enrolled count,
finds the first eligible learner, removes them from the waitlist and adds them to the enrolled set. Another thread could
act between any two of those steps. `ConcurrentHashMap` also does not keep arrival order.

`LearnerDirectory` does use a `ConcurrentHashMap`. That is enough there, because each lookup or update involves only one
learner's record.

### Why one intrinsic lock is sufficient

- There is one offering, so there is no unrelated work for the lock to hold up.
- The work under the lock is short and in memory. Logging and metric counters run after it is released.
- Java releases the lock automatically, even if an exception is thrown.
- `CourseOffering` uses only one lock and calls nothing that waits for another, so it cannot deadlock.

### Assumptions

- **One running copy** of the application holds all the state.
- **The predicate stays fast.** It runs inside the lock. If it became a network call, one slow lookup would hold up every
  request, so eligibility would need a timeout or a different approach.
- **Queue order is the order in which requests get the lock.** For requests arriving at almost the same moment, Java does
  not guarantee that this matches their network arrival order.
- **Eligibility is judged when it is checked.** A later change to a learner's record is not applied to a seat already
  given.

### Limits with several instances

`synchronized` works only inside one Java process. It is not a distributed lock. Two running copies would each have their
own seats and waitlist, so together they could enroll twice the capacity, and a learner could hold a seat in both. All
state is also lost on restart.

### How this could evolve with PostgreSQL

This is not implemented, because the brief rules out a new database. The rules would stay the same; the database would
replace the in-memory sets and the lock.

| Need | Approach |
|---|---|
| No duplicates | One `enrollment` row per learner, with a unique constraint on `(offering_id, learner_id)` and a status of `ENROLLED` or `WAITLISTED` |
| Persistent FIFO order | An increasing `queue_number`, assigned while the offering row is locked. Gaps are harmless because only the order matters |
| Atomic changes | One transaction for each enroll, and one for each drop together with its promotions |
| Locking | Lock the offering row first with `SELECT ... FOR UPDATE` |

A drop would look like this:

```sql
BEGIN;
SELECT capacity FROM offering WHERE id = :offering FOR UPDATE;  -- one change at a time per offering
DELETE FROM enrollment
 WHERE offering_id = :offering AND learner_id = :learner AND status = 'ENROLLED';
-- If no row was deleted, stop and report NOT_ENROLLED.
-- Otherwise, while seats are open, take waiting learners by queue_number,
-- skip those who do not qualify, and set the others to ENROLLED.
COMMIT;
```

The row lock does the job `synchronized` does today, but it works across every running copy, and different offerings would
not block each other. It works only if every enroll and drop locks the offering row first. PostgreSQL's default isolation
level, Read Committed, is then enough.

The unique constraint is a safety net against duplicates. It cannot enforce capacity, which still depends on the row
lock.

### Options compared

| Option | What it provides | Suitability for this assignment |
|---|---|---|
| `synchronized` | One thread at a time within one process, released automatically | **Chosen.** The simplest option that protects the whole workflow |
| `ReentrantLock` | The same protection, plus timeouts, interruptible waiting and optional fair ordering | Would work, but those extras are not needed, and it must be released by hand in a `finally` block |
| `ConcurrentHashMap` | Safe individual operations | Not sufficient alone: it cannot protect steps that span seats and the waitlist |
| Database transactions | Durable, atomic changes shared by several instances, when combined with row locking | The right choice for several instances, but outside the brief |

## Observability

| Metric | Meaning |
|---|---|
| `enrollment.requests` (by `action`, `outcome`) | What learners asked for and what happened |
| `enrollment.promotions` | Learners given a seat through another learner's request |
| `enrollment.seats.available` | Free seats now |
| `enrollment.waitlist.size` | Learners waiting now |

Free seats above zero while learners are waiting means that nobody was eligible when seats were last filled. Requests
for unknown learners and malformed requests are counted in Spring's standard `http.server.requests` metric.

## Other tradeoffs

- **Repeating an enroll request succeeds (200), but repeating a drop is an error (409).** A repeated enroll still leaves
  the learner with what they asked for. A repeated drop has nothing to act on, and the brief asks for a clear result.
- **Changing completed courses is not available over HTTP.** Without login, anyone could make themselves eligible. Tests
  change the in-memory record directly to exercise the policy.
