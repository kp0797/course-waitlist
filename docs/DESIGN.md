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

## Invariants

These hold after every request, including refused ones:

1. The number of enrolled learners never exceeds capacity.
2. A learner is enrolled, waiting, or neither. They are never both and never listed twice.
3. The waitlist stays in arrival order.
4. Nobody receives a seat without meeting the prerequisite at that moment.
5. A refused request changes nothing.

## Prerequisite and waitlist policy

**Prerequisite.** A learner must have completed one configured course (`CS101` for `CS201`). This is checked when they
ask to enroll and again when a seat could be given to them, because a record can be corrected in between.

**Ineligible while waiting: skip and retain.** A waiting learner who no longer qualifies is passed over, keeps their
place, and is considered again the next time seats are filled. An ineligible learner who is not yet waiting is refused.

| Alternative | Why it was not chosen |
|---|---|
| Remove the learner | A temporary record error would cost them their place |
| Wait for the learner at the front | One ineligible learner would block everyone behind them while a seat sits empty |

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

## Concurrency and persistence

Each operation on `CourseOffering` holds a single lock, so a drop and its promotion happen as one step. Two requests can
never take the same seat. The work is short and in memory, so one lock is enough for one offering.

The eligibility check runs inside the lock. That is safe for an in-memory lookup. If it became a network call, it would
need a timeout or a different approach, or one slow lookup would hold up every request.

State is not persisted. Moving to a database would mean replacing the lock with a transaction that locks the offering
row, and adding a unique constraint on the learner.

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
