# Design specification

## Scope

The service handles enrollment, dropping and waitlist promotion for one offering. No starter project was supplied, so
it uses the brief's fallback: a small service with an in-memory store. A frontend, course catalog, login, database and
deployment are excluded by the brief.

## Structure

```mermaid
flowchart LR
    Client -->|HTTP| Controller[EnrollmentController<br/>validates input, sets status codes]
    Controller --> Service[EnrollmentService<br/>known learner?, logs, metrics]
    Service --> Offering[CourseOffering<br/>seats, waitlist, lock, all rules]
    Service --> Directory[LearnerDirectory<br/>completed courses]
    Offering -.->|meets prerequisite?| Directory
```

`CourseOffering` is plain Java with no Spring dependency, so the rules can be read and tested on their own.

The code is grouped by role under `com.example.waitlist`, and the tests follow the same layout:

| Package | Contains |
|---|---|
| `controller` | HTTP endpoints |
| `dto` | Request and response bodies |
| `service` | Coordination, logs and metrics |
| `entity` | The offering, its rules and their results |
| `repository` | Learner records |
| `config` | Validated settings |
| `exception` | Refusals and how they become HTTP errors |

`entity` holds plain in-memory objects, not database entities, because the brief rules out a database.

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
