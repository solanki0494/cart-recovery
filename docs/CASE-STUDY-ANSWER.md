# Abandoned Cart Recovery - Case Study

Dec 4, 2026 · Mohit Solanki

I designed and built an event-driven system that detects abandoned carts, schedules up to three reminders, and cancels them the moment a shopper buys, clears, or comes back. My answer to the Staff Engineer (Backend) case study has two parts:

- **This design document**: metrics, detection, cancellation, idempotency, failure handling, the secondary topics, and the basic sizing behind each choice.
- **A runnable pipeline**: five small Spring Boot services on Postgres, Kafka, and Debezium, plus a fake-clock verifier. The verifier pushes about 25 hours of fake time through the real pipeline and checks which reminders fire. Result: 12/12 steps pass. The actual send is not built, as the brief asks. Mock channels log "would send".

Where a detail wasn't given, I state my assumption and the question I'd ask.

## 1. The problem

The goal is **recovery**: get people who left a cart to come back and buy *because we reminded them*. I'm not trying to reduce abandonment itself. So the number that matters is how many more carts we recover than we would with no reminder at all (section 3).

| Term | Definition |
| --- | --- |
| Activity | Add, edit or remove an item. Each one resets the inactivity clock. |
| Abandoned | No activity for X minutes (default 30), and the cart is not purchased or cleared. Derived when a timer fires, never stored as a cart status. |
| Reminders | Default 30 min / 1 h / 24 h, counted from **last activity**, not from detection. Otherwise detection delay adds to the offset and reminder 1 lands at +60 min. Rule: every offset must be at least X. |
| Stop | Purchased, cleared, or resumed (any new edit). |
| Recovered | That cart is purchased within 7 days of abandonment. |

**Systems outside mine that I depend on:**

- **Cart Service**: cart events, and the truth read before each send.
- **Order / payment (OMS)**: "did they actually pay?" Last check before a send.
- **Identity**: guest-to-user login, and the user's email or device token.
- **Consent / preferences**: opt-outs.
- **Notification providers**: email (e.g. SES) and push (FCM / APNs).

**Non-functional requirements:**

- Never slow down or break checkout. We only read from Cart Service, and we sit behind Kafka.
- About 5k events/s at peak, with spikes above that. Stateless services that scale out.
- At-least-once everywhere, so every step is idempotent.
- Correctness over completeness: a wrong reminder (after a purchase, or a duplicate) is worse than a missed one.
- Available: on failure we delay, we don't lose state.
- Cost-aware and observable: lag, due-job age and DLQ size all have alerts.

## 2. Assumptions and questions

The design rests on five assumptions. Each one can change, and the questions below would change the design if answered differently.

**Assumptions:**

1. Cart Service is the source of truth. Each cart has a version that goes up on every change, plus a "get cart" read I can trust.
2. 5k events/s is the busy-hour peak, about 3x the daily average. A sale is about 10x average.
3. Only shoppers we can contact (logged in, or an email captured with consent) can be reminded. In the demo code every guest counts as not contactable.
4. The notification provider accepts an idempotency key.
5. The attribution window is 7 days.

**Questions I'd ask the business and other teams:**

1. Do offsets count from last activity or from detection? I picked last activity.
2. Is "resumed" only a cart edit, or also opening the app or viewing the cart? Today I only see cart events.
3. If someone comes back and abandons again, restart at reminder 1 or continue? I continue, because restarting is spam.
4. Is it OK to keep 5% of users as a permanent holdout that never gets reminders?
5. Can Cart Service take two reads per reminder (about 4k/s at peak)? See section 12.

## 3. Metrics

The one metric is **incremental recovery rate**: recovery in the reminded group minus recovery in a holdout that never gets reminded.

- **Recovery rate** = carts purchased within 7 days ÷ eligible abandoned carts
- **Incremental recovery** = recovery rate (reminded) − recovery rate (holdout)

* The denominator is **eligible abandoned carts** (abandoned and contactable), not all carts. All carts would make the number tiny and meaningless.
* Raw recovery alone proves nothing, because many people come back on their own. The holdout tells me how many.

**Control group.** 5% of users go into a holdout. They are detected and counted, but never reminded. The split is hash(experimentId + userId) mod 100: random, but sticky. The first assignment is saved and never changes. The holdout is drawn *after* the eligibility check, so both groups are the same kind of shopper.

**Other success numbers** (useful, but they don't prove value on their own):

- Incremental revenue per eligible cart (reminded vs holdout).
- Delivery success rate, open rate, click rate.
- Time to first reminder: from the cart going idle to reminder 1 going out. Target ≈ 30 min.
- Which stage drove the purchase (is reminder 3 worth it?), and time from reminder to purchase.

**Guardrails (how I'd know it's doing harm):**

| Guardrail | Why |
| --- | --- |
| Unsubscribe / opt-out rate per reminder, per stage | The first-order signal: the unsubscribe event itself, not something indirect like "fewer orders" |
| Spam complaints, bounces | Hurts email reputation for all of the company's email |
| Reminders sent after a purchase | Should be \~0. Join sent reminders with order time |
| Cannibalization: AOV and discount use, holdout vs reminded | With discounts, people may learn to wait for the coupon |
| Messages per user per day | Over-notification |
| Cost per incremental recovered cart | \~$5k/day in email at our volume; it must pay for itself |

If the reminded group's unsubscribe rate goes clearly above the holdout's, I turn reminders off: remindersEnabled = false in the policy. It takes effect within about a minute, stops journeys already running, and needs no deploy. Stopping the *experiment* would not help: with no experiment running, everyone gets reminders, holdout included.

**Operational signals, kept separate from the business numbers:**

- % of scheduled reminders suppressed before sending. A high number means X is too short, so I tune X with it.
- Detection lag, and how late a reminder fires compared with its due time.
- Kafka consumer lag, dead jobs, DLQ size.

## 4. Sizing

The load fits one Postgres primary per service at average and peak, so there's no sharding now. Only the 5k/s comes from the brief; everything else below is my assumption.

| Quantity | Calculation | Result |
| --- | --- | --- |
| Average events/s | 5,000 / 3 | \~1,700/s |
| Events per day | 1,667 × 86,400 | \~144M |
| Carts per day | 144M / 4 events per cart | \~36M |
| Abandoned (70%) | 36M × 0.7 | \~25M |
| With a user (90%), not in holdout (95%) | 25M × 0.9 × 0.95 | \~21.5M journeys |
| Reminders sent, after opt-outs and drop-off | \~19M + 17M + 15M | \~52M/day |
| Reminders per second | 52M / 86,400 | \~600/s avg, \~1.8k peak, \~6k in a sale |
| Kafka traffic | \~2.6k msg/s × 350 B | < 1 MB/s avg, \~9 MB/s in a sale |
| Email cost | 52M × $0.10 per 1,000 | \~$5k/day |

**What the numbers decide:**

- **Bandwidth is tiny.** Kafka is there to buffer spikes, keep per-cart order (key = cartId) and allow replay. Not for throughput.
- **Database writes are the real limit.** Counted per operation: \~3 rows per cart edit, \~2.4 per event in the detector, \~6 per reminder job. That's \~13.5k row writes/s on average and \~40k at peak, over 3 databases. I plan for 12k writes/s per primary (60% of \~20k; needs a load test). Average fits easily. At peak the detector and reminder databases are at about that limit, and cart-db goes over it: 3 × 5k = 15k/s, 75% of the assumed maximum. It still fits without sharding, but with less headroom, so cart-db is the first one to load test and shard.
- **A planned 10x sale** is when sharding becomes necessary. Cart tables shard by cartId. Timer and job tables stay **partitioned by time** (fire\_at), never by cartId; otherwise "what's due now?" has to ask every shard. If the scheduler has to split, each shard gets its own poller over its own time index.
- **No cron scan.** Scanning a 36M-row table every minute is waste. One timer per idle cart is far cheaper.

**Tech choices:**

| Choice | Why |
| --- | --- |
| Kafka over SQS / Pulsar | Per-cart ordering, replay from an offset after a bug, and Debezium already writes to it. SQS has no replay and only limited ordering (FIFO groups). Pulsar would work but is less common to run. |
| Postgres for timers and jobs, **not Redis TTL** | Redis expiry events aren't guaranteed, are lost on failover, and one TTL per key doesn't fit a 3-step journey that changes. |
| Transactional outbox + Debezium | A DB write and its event commit together; they can't drift apart. |
| Stateless services | State lives in Postgres and Kafka, so any service scales out. |

## 5. High-level design

The system is a pipeline of five small services. Every state change travels through a transactional outbox and Kafka, so a database write and its event can never get out of sync. The only direct calls are reads.

### Context

```text
We only read from other systems; nothing we do can slow checkout

  ┌──────────┐      ┌──────────────┐  ┌──────────────┐  ┌──────────────┐
  │ Shopper  │      │   Identity   │  │ Order / OMS  │  │   Consent    │
  └────┬─────┘      │login, contact│  │did they pay? │  │   opt-outs   │
       │            └──────▲───────┘  └──────▲───────┘  └──────▲───────┘
       ▼                   │ read            │ read            │ read
  ┌─────────────────┐   ┌──┴─────────────────┴─────────────────┴──────┐
  │  Cart Service   │──►│        Cart recovery system (mine)          │
  │sends cart events│   │      detect, schedule, check, dispatch      │
  │answers truth    │◄──│  reads other systems, never writes to them  │
  │reads            │   └──────────────────────┬──────────────────────┘
  └─────────────────┘                          │ send
                                               ▼
                                   ┌────────────────────────┐
                                   │ Notification providers │
                                   │ email, push (SMS later)│
                                   └────────────────────────┘
```

The recovery system only reads from Cart Service, Order, Identity and Consent, and its one outbound action is a send to the providers. Checkout never waits on us.

### Component architecture

```text
State changes flow through outbox + Kafka; only reads are direct calls

        ┌──────────────────────────────────────────────┐
  ┌────►│ cart-service                                 │
  │     │ source of truth; cart + outbox row in one tx │
  │     └──────────────────────┬───────────────────────┘
  │                            │ Debezium reads the outbox
  │     ┌──────────────────────▼───────────────────────┐
  │     │ Kafka: cart-events (key = cartId)            │
  │     └──────────────────────┬───────────────────────┘
  │     ┌──────────────────────▼───────────────────────┐      ┌────────────────────────────┐
  │     │ cart-activity-processor                      │─────►│ policy-configuration       │
  │     │ listener: latest cart state, arms one timer  │      │ window + offsets, versioned│
  │     │ detector: due timers (SKIP LOCKED), every 5 s│      │ read by detector + journeys│
  │     └──────────────────────┬───────────────────────┘      └─────────────▲──────────────┘
  │                            │ Debezium reads the outbox                  │
  │     ┌──────────────────────▼───────────────────────┐                    │
  │     │ Kafka: cart-abandoned                        │                    │
  │     └──────────────────────┬───────────────────────┘                    │
  │     ┌──────────────────────▼───────────────────────┐────────────────────┘
  │     │ reminder-service                             │      ┌────────────────────────────┐
  └─────│ journey manager: start, continue, drop dups  │─────►│ experiment-engine          │
 truth  │ scheduler: next reminder only, by fire_at    │      │ holdout / variant, sticky  │
 read   │ dispatcher: truth check, rules, mark SENT    │      │ called once per new journey│
        └──────────────────────┬───────────────────────┘      └────────────────────────────┘
                               │ Debezium reads the outbox
        ┌──────────────────────▼───────────────────────┐
        │ Kafka: reminder-send                         │
        └──────────────────────┬───────────────────────┘
        ┌ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─▼─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─┐
        │ sender (mock): re-checks the cart, then logs │
        │ NotificationChannel: Email / Push, logs only │
        └ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─┘
```

Top to bottom: a cart edit becomes a cart event, a long enough silence becomes CartAbandoned, and each due reminder becomes a reminder-send event. Every topic is keyed by cartId, so one cart's events stay in order.

### Logical components and where they run

| Logical component | Job | Runs in |
| --- | --- | --- |
| Cart Service | Source of truth for carts. Publishes add / edit / remove / checkout / clear / login-link events | cart-service (stand-in for the real one) |
| Abandonment detector | Keeps the latest cart state, one timer per idle period, emits CartAbandoned | cart-activity-processor |
| Policy config | Inactivity window + reminder offsets, versioned | policy-configuration |
| Experimentation service | Holdout / variant per user, sticky, exposure logged | experiment-engine |
| Journey manager | One journey per cart: start, continue after a resume, ignore duplicates | reminder-service |
| Notification scheduler | Generic "run job K at time T". Knows nothing about carts | reminder-service (package scheduler) |
| Suppression / guardrail engine | Purchased? Resumed? Opted out? Late? Cool-down? Daily cap? | reminder-service (inside the dispatcher) |
| Notification dispatcher | Due job → checks → mark SENT + publish → schedule the next stage | reminder-service |
| Personalization + channels | Name + current cart items, versioned template, NotificationChannel strategy | mock in reminder-service (package sender): channels only log |

**How they talk:**

- **Async (Kafka + outbox)** for everything that changes state: cart-events, cart-abandoned, reminder-send.
- **Sync (REST)** only for reads: policy (cached), experiment assignment (once per journey), and the cart truth read (twice per reminder: at dispatch and right before the send).
- A logical component is not always its own deployment. The detector runs next to the cart state it needs, and the scheduler is a package inside reminder-service. Either can be split out later without changing any event.

### End-to-end flow

1. A shopper edits a cart. Cart Service saves the cart and an outbox row in one transaction, and Debezium publishes it to cart-events.
2. The listener ignores old or duplicate versions, saves the latest state, and arms a timer at last\_active + 30m only if the cart has none.
3. When the timer is due, the detector checks the cart: not ACTIVE → drop the timer; edited since → new timer; idle 30 min or more → CartAbandoned (section 6).
4. The journey manager ignores a version it has already seen. Otherwise:
   - Guest with no contact: INELIGIBLE, counted but never reminded.
   - Existing journey: continue at the next stage, never stage 1 again.
   - New journey: ask experiment-engine. Holdout → HOLDOUT. Reminded → ACTIVE, with a job for stage 1 at last\_active + 30m.
5. When a job is due, the dispatcher runs its checks and either suppresses it or sends it in one transaction (section 7).
6. The sender checks once more (too old? reminders off? cart changed?), picks a channel and hands the reminder to the provider with its idempotency key.

### Data stores

| Database (one per service) | Main tables | Pattern |
| --- | --- | --- |
| cart-db | carts, outbox | Cart row + event in one transaction |
| cart-activity-db | cart\_activity, abandonment\_timer, outbox | Timers keyed (due\_at, cart\_id), partitioned by day, old days dropped |
| reminder-db | journey, scheduled\_job, dead\_job, notification, outbox | Jobs keyed (fire\_at, job\_key), partitioned by day; UNIQUE (cart\_id, stage) WHERE SENT |
| experiment-db | experiment, variant, assignment | Sticky assignment doubles as the exposure log |
| policy-db | policy | Versions never change; the current one carries the kill switch |

Time-ordered tables are partitioned by **time**, never by cartId, so "what's due now" reads one partition through the primary-key index. No scans.

### Deployment size

|  | Average (\~1.7k events/s) | Peak (5k/s) | Sale (10x average) |
| --- | --- | --- | --- |
| App pods | 11 | 17 | 48 |
| Postgres primaries (+1 standby each) | 5 | 5 | 14 (cart tables by cartId; job tables stay time-partitioned) |
| Kafka brokers / Connect workers | 3 / 2 | 3 / 2 | 3 / 3 |
| Reminders/s | \~600 | \~1.8k | \~6k |

Each fleet scales on its own signal: the detector on consumer lag, the dispatcher on the age of the oldest due job, the sender on in-flight sends. Idempotency keys per hop are in section 8, and failure behaviour in section 9.

## 6. Detection: event-driven

I chose event-driven detection: events keep each cart's state fresh, and one timer row per idle period fires when time passes. Abandonment is the *absence* of an event, so no event can trigger it on its own.

| Option | Verdict |
| --- | --- |
| Batch cron: where last\_active\_at < now - 30m | Rejected. Scans millions of rows every run, and that index changes 5k times a second |
| A timer for every edit | Rejected. 5k timers/s, almost all useless |
| Flink / Kafka Streams with event-time timers | The textbook way. I'd move to it at \~10x scale, or if the company already runs Flink. Too much new infra for this load |
| **Chosen: event-driven state + one timer row per idle period in Postgres** | Fits the load on one DB, no new infra, easy to debug with SQL, easy to fake the clock |

```text
One timer per idle period; abandonment is decided when it fires

              ┌───────────────────────────────────────────────┐
              │ Cart event: add, edit, remove, checkout, clear│
              └───────────────────────┬───────────────────────┘
              ┌───────────────────────▼───────────────────────┐
              │ Save latest cart state                        │
              │ no timer yet? insert one at last_active + 30m │
              └───────────────────────┬───────────────────────┘
                                      │ later edits don't move it (debounce)
              ┌───────────────────────▼───────────────────────┐
              │ Detector claims due timers                    │
              │ every 5 s, SKIP LOCKED, cutoff = now - lag    │
              └───────────────────────┬───────────────────────┘
                                      │ time passes
                              ◇ Cart state now? ◇
               ┌──────────────────────┼──────────────────────┐
               ▼                      ▼                      ▼
     ┌──────────────────┐  ┌────────────────────┐  ┌────────────────────────┐
     │ Not ACTIVE       │  │ Edited since       │  │ Idle for 30 min or more│
     │ drop the timer   │  │ new timer at       │  │ CartAbandoned via      │
     │                  │  │ last_active + 30m  │  │ outbox                 │
     └──────────────────┘  └────────────────────┘  └────────────────────────┘
```

The timer, the cart state and the CartAbandoned outbox row change in the same transaction, so an abandonment is never lost and never emitted twice. 21 rapid edits produce 1 timer row.

- **Time-partitioned:** the timer table's primary key is (due\_at, cart\_id), partitioned by day. "What's due" reads one partition through the index. Old days are dropped, not deleted row by row.
- **Silence is not inactivity.** If Kafka or Debezium stops, every cart *looks* idle. So the cutoff is now minus ingest lag, and the detector pauses if no events arrive for 2 min. Detection gets late, never wrong.
- **Identity-blind:** guests get timers too, so a guest who logs in later is already tracked. Who can be reminded is the next stage's decision.

## 7. Mid-flight cancellation

Nobody who just checked out gets a reminder, because every reminder re-reads Cart Service at the moment it fires. Two choices make that work.

**a) Only the next reminder exists as a job (a chain).** When reminder 1 is sent, the dispatcher schedules reminder 2, and so on. There is at most one pending job per cart, so cancelling never means hunting down future rows.

**b) Check the source of truth right before each send.** Not the projection, and not a cache that can be stale: Cart Service, on its primary. The journey remembers the cart version it was created for, and any newer version means "something changed, don't send".

```text
Every reminder re-checks the truth before it goes out

  Poller claims due job (SKIP LOCKED)
        │
        ▼
  Cart Service reachable? ─────────────── no ──► retry in 1 min (max 10), then dead_job
        │ yes
  Purchased or cleared? ───────────────── yes ─► SUPPRESSED, journey CANCELLED
        │ no
  Newer cart version? (came back) ─────── yes ─► SUPPRESSED (RESUMED), journey PAUSED
        │ no
  Opted out? ──────────────────────────── yes ─► SUPPRESSED, journey CANCELLED
        │ no
  Next stage already due too? (backlog) ─ yes ─► SKIPPED_LATE, go to the next stage
        │ no
  Reminded this user in the last 30 min? yes ─► move job to last send + 30 min
        │ no
  Kill switch off? ────────────────────── yes ─► SUPPRESSED (REMINDERS_OFF)
        │ no
  3 reminders to this user today? ─────── yes ─► SUPPRESSED (CAPPED)
        │ no
  This cart + stage already SENT? ─────── yes ─► drop it (duplicate)
        │ no to all
        ▼
  ┌──────────────────────────────────────────────────────────────────────────────┐
  │ All clear: send, in ONE transaction                                          │
  │ delete job + notification SENT + outbox reminder-send + schedule next stage  │
  └──────────────────────────────────────────────────────────────────────────────┘
        │ outbox, Debezium, Kafka (can wait here in an outage)
        ▼
  Sender, right before handing off:
  Over 10 min old, reminders off, or cart changed? ─ yes ─► dropped
        │ no
        ▼
  Provider
```

Why not "delete future jobs when the purchase event arrives"? The purchase event can arrive *after* the reminder fires (Kafka lag), and the shopper gets "you forgot your cart" right after paying. Reading the truth at send time is correct even then. An early cancel can be added later to save work, but correctness doesn't depend on it.

Example: last edit 10:00, bought 10:35.

| Time | What happens |
| --- | --- |
| 10:30 | Reminder 1: cart ACTIVE → sent, reminder 2 scheduled for 11:00 |
| 10:35 | Shopper buys |
| 11:00 | Reminder 2: cart PURCHASED → suppressed, journey cancelled |
| +24 h | Reminder 3 was never created |

**Weak spot, said out loud:** if they pay at 10:59:59.9 and the read happens before that commits, reminder 2 can still go out. Closing that fully would need a lock on the cart across services, which isn't worth it. The bigger gap is *after* the dispatcher's check: the event still has to pass through the outbox and Kafka, and in an outage it can wait there for hours. So the sender reads the cart again right before handing off, and drops anything older than 10 minutes. That leaves a window of milliseconds at the very end.

**Re-abandonment.** If someone comes back and leaves again, the journey continues at the next stage. They never get reminder 1 twice.

```text
A journey never restarts at reminder 1

                                                    ┌──────────────────────────┐
                                             ┌─────►│ COMPLETED                │
                                             │      │ last stage sent          │
  ┌───────────────┐ reminded ┌─────────────────┐    └──────────────────────────┘
  │ CartAbandoned │─────────►│ ACTIVE          │
  └──┬────┬───────┘          │ reminders in    │    ┌──────────────────────────┐
     │    │                  │ progress        │───►│ CANCELLED                │
     │    │                  └──┬───────────▲──┘    │ bought, cleared or       │
     │    │          came back  │           │ re-   │ opted out                │
     │    ▼                     ▼           │ aband.└──────────────────────────┘
     │  ┌───────────────────┐ ┌─────────────┴──────────┐
     │  │ HOLDOUT           │ │ PAUSED                 │
     │  │ 5% control, never │ │ waits; resumes at next │
     │  │ reminded          │ │ stage                  │
     │  └───────────────────┘ └────────────────────────┘
     ▼
  ┌───────────────────┐
  │ INELIGIBLE        │
  │ guest, no contact │
  └───────────────────┘
```

HOLDOUT and INELIGIBLE journeys are still stored, because the metrics in section 3 are calculated from them.

## 8. Idempotency and delivery

Every hop carries its own idempotency key, so a duplicate anywhere on at-least-once infrastructure is dropped at the next step.

| Duplicate | Key | How it's handled |
| --- | --- | --- |
| Same cart event twice | cartId + version | Older or equal versions are ignored |
| Same CartAbandoned twice | cartId + cartVersion | The journey already has that version, so ignore it |
| Same job fires twice (two pollers, crash, retry) | UNIQUE (cart\_id, stage) WHERE status = SENT | SKIP LOCKED gives each job to one worker; a stage can be marked sent only once |
| Same reminder-send message twice | idempotencyKey = cartId:stage | The sender passes it to the provider |

"Mark as sent" happens in **one transaction** with the outbox row and the next job. We never mark it sent without the event going out, and never send without marking it.

## 9. Failure handling

My rule: **a missed reminder is cheaper than a wrong one.** When unsure, don't send; when a dependency is down, delay rather than lose state.

| Failure | What happens |
| --- | --- |
| Bad message (invalid JSON, missing field) | Goes to a DLQ topic with the reason. Retrying can't fix it |
| Our DB is down | The Kafka batch is retried every second, never skipped. Safe because of versions |
| Kafka / Debezium down | Events wait in each outbox (the WAL). Detector pauses. No cart state is lost, only late. Reminders that waited over 10 min are dropped on purpose |
| Cart Service down when a reminder is due | Don't send. Retry the job every 1 min, 10 times, then move it to dead\_job. Replay = insert it back into scheduled\_job |
| experiment-engine down | Retry every second for up to 5 min. After that still send, but mark the journey "not in experiment" and leave it out of the analysis |
| policy-configuration down | Use the last cached policy, or the built-in default |
| Service crashes mid-batch | Transaction rolls back, jobs are still due, the next poll picks them up |
| Provider fails / 429 (sender) | Rate limit per provider, backoff, circuit breaker, DLQ + replay. Dedupe by idempotency key |

**Kafka down is not "just poll the DB".** Each producer keeps writing its outbox, and Postgres keeps the WAL until Debezium reads it, so nothing is lost and order is kept. Jobs already scheduled still fire, because the dispatcher reads its own DB and Cart Service, not Kafka; their send events wait in the outbox. When Kafka is back, the sender drops those older than 10 minutes and re-checks the cart for the rest, so nobody is reminded about a cart they bought during the outage. Detection pauses on purpose, because with no events every cart would look idle. The risk is the WAL filling the cart-db disk, so I alert on replication slot lag.

**If a backlog builds up, how I'd find the cause:**

| Symptom | Bottleneck | Recovery |
| --- | --- | --- |
| cart-events consumer lag growing | Detector / cart-activity-db | Add pods (up to 24 partitions ÷ 4 threads = 6), check DB write latency |
| Oldest due job getting older | Poller / dispatcher / Cart Service reads | More poller threads or pods, check truth-read latency |
| Outbox rows not draining | Debezium / Kafka | Restart the connector, watch slot lag |
| dead\_job growing | A dependency is down | Fix it, then replay from dead\_job |

Old reminders are skipped twice: by the "late" rule in the dispatcher and by the 10-minute limit in the sender. So catching up never sends several stale messages for one cart.

## 10. Secondary topics

### Guest users: merge on login

Detection doesn't care who owns the cart, so guests get a timer like everyone else. A guest has no contact, so their journey is INELIGIBLE and nothing is scheduled. When they log in, Cart Service moves the cart to the user (USER\_LINKED, new version), and the next idle period produces a normal CartAbandoned for that user.

- If the guest gave an email at add-to-cart (with consent), they can be reminded by email before login. I hold that until the identity service confirms the email.
- If the user already had a cart: **merge** (union of items, keep the larger quantity). The guest cart is what they were doing a minute ago. Throwing it away loses real intent, and the shopper sees items vanish. Merging is Cart Service's job; I just see a new version.
- One user can have several carts (devices, merged guest carts), so the cool-down and daily cap count per **user**, not per cart.

### Experimentation: assign by userId

| Unit | Pro | Con |
| --- | --- | --- |
| **userId (chosen)** | The same person on phone and laptop, or before and after login, stays in one group. Clean comparison | Guests aren't in the experiment, but we can't remind them anyway |
| sessionId | Covers guests | One person can land in both groups, which blurs the result |

- Groups: holdout (no reminders) vs control (current reminders) vs treatment (the new variant). Every variant is a random split of the same population, never "segment A gets this, segment B gets that". No rebucketing after start.
- Exposure is logged at assignment, and every notification row stores its variant, so I know who was actually reminded, not only who was assigned. Attribution: purchase of that cart within 7 days.
- Timing tests (30 vs 60 min) = a variant pointing at a different policy version. Message tests = variant name. The template is picked **at send time** from the stored variant, so content changes need no rescheduling.
- Channel tests (email vs push) and frequency tests (2 vs 3 reminders, cap size): the variant carries the setting, and the dispatcher reads it when deciding the next stage. The experiment plugs into the frequency decision with no new code path.

### Load spikes: delay, don't drop or reject

- **Reject** would push back on Cart Service, and checkout must never slow down because of us.
- **Drop** loses state, so we'd miss carts or remind the wrong people.
- **Delay (chosen):** Kafka holds the backlog, the detector catches up (cutoff = now − ingest lag keeps it correct), and jobs fire late. The one thing I do drop is **stale reminders**: if reminder 1 is so late that reminder 2 is already due, skip 1.

Example: an unplanned 1-hour burst at 10x leaves \~30M events behind, which drain in \~75 min. Late, but correct.

### Personalization: load at send time

Greeting plus cart contents is enough. The reminder-send event carries only ids (userId, cartId, stage, variant). The sender loads the first name and the **current** cart items at send time. If I copied the items into the job, a 24-hour-old reminder could show items the shopper already removed.

Channels use the **Strategy pattern**: a NotificationChannel interface, with EmailChannel and PushChannel implementing it. ReminderSender reads reminder-send and picks the channel by variant. In the demo they are mocks that only log "would send", as the brief asks. Adding SMS is one new class.

## 11. What I built

The pipeline runs end to end in Docker, and the fake-clock verifier passes **12/12 steps** over \~25 hours of fake time in a few minutes. Stack: Java 21, Spring Boot, Postgres, Kafka, Debezium. Each service has its own database and no shared code.

| Service | Role |
| --- | --- |
| cart-service | Stand-in for Cart Service. Cart + outbox row in one transaction |
| cart-activity-processor | Listener (latest cart state) + abandonment detector |
| policy-configuration | Inactivity window + offsets, versioned |
| experiment-engine | Holdout / variant per user, sticky |
| reminder-service | Journey manager, generic scheduler, dispatcher, mock channels (Strategy) |
| pipeline-verifier | Fake-clock verifier |

**How the fake clock works.** Every service reads "now" from an injected Clock. The verifier moves time forward through a shared offset file, drives real carts through the real pipeline, and checks only what comes out of Kafka (cart-abandoned and reminder-send). A step passes when the outputs match exactly, with nothing missing and nothing extra. Outputs are counted, so the same reminder fired twice fails the run.

| Cart | Behaviour | Verified |
| --- | --- | --- |
| P1 | Idles | Reminders at 30 min, 1 h, 24 h |
| P2 | Buys at +36 min | Only reminder 1, then nothing |
| P3 | Edits at +10 min | Everything shifts by 10 min |
| P4 | Holdout user | Detected, never reminded |
| P5 | Guest | Detected, never reminded |
| P6 | Comes back at +46 min, leaves again | Reminder 2 suppressed, then continues at reminder 2 (not 1) |

Also tested separately: cool-down and daily cap across two carts of one user, Cart Service down (retry → dead\_job → replay, nothing sent blindly), duplicate CartAbandoned, Debezium paused while a shopper buys (the waiting reminder is dropped), the kill switch on a running journey, a 7-day offset, replay of a 12-day-old event, Postgres down for 75 s, and 100k events drained at \~22k events/s on a laptop.

Run: build the images, docker compose up -d, then java -jar pipeline-verifier/build/libs/pipeline-verifier.jar (exit code 0 = pass). Full steps are in the repository's README.md (github.com/solanki0494/cart-recovery).

## 12. Known weak spots

These are the parts I'd fix or validate first before production.

1. **Two Cart Service reads per reminder** (dispatcher and sender), \~4k/s at peak. That's real load on a team I don't own. Fix: a batch "get carts" endpoint plus a status cache on their side. But a stale cache after a purchase is exactly the bug I'm avoiding, so checkout must update the cache.
2. **One job per transaction in the poller.** It runs 8 threads per pod (safe because of SKIP LOCKED), but each job is its own transaction and Cart Service call. For a sale I'd claim jobs in batches, as the detector does.
3. **A long experiment-engine outage leaks into the holdout.** After 5 minutes of retries we remind anyway, so a holdout user can get a reminder. The journey is left out of the analysis, but that user's other carts still count as holdout. Fix: compute the holdout locally with the same hash, or leave users reminded this way out of the analysis completely.
4. **Opt-out is a stub.** It needs a real consent service, and an unsubscribe must take effect immediately.
5. **The 70% / 90% / 12k-writes-per-DB numbers are guesses.** They decide cost and whether I need sharding. I'd measure them before buying provider quota.
6. **The mock sender has no table of its own.** It relies on the provider honouring the idempotency key to drop duplicates. And a reminder it drops still has a SENT row from the dispatcher, so it counts towards the daily cap, and "reminders sent" must be measured at the sender. A small "sent / dropped" table in the sender fixes both.
7. **Postgres timers instead of Flink.** Right for this size and simpler to run. At \~10x I'd move detection to Flink. The CartAbandoned event stays the same, so nothing downstream changes.

## 13. Full high-level design

This section is the complete reference: every service, its sub-components, its database, the topics between them, and the outside systems. Sections 5–9 explain the reasoning; this section is the detail.

```text
Every service owns its database; every event leaves through an outbox

   ┌─────────┐
   │ Shopper │
   └────┬────┘
        ▼
   ┌──────────────────────────────────────────────────────────────┐   ┌──────────────────────┐
 ┌►│ cart-service (:8080)                       ┌────────────────┐│◄──│ Identity             │
 │ │ REST: add, update, remove, checkout, clear │ cart-db        ││   │ guest login          │
 │ │ link-user: guest cart moves to the user    │ carts, outbox  ││   └──────────────────────┘
 │ │ one tx: cart row + outbox row              └────────────────┘│
 │ │ @Version conflict: 409, client retries                       │
 │ └───────────────────────────────┬──────────────────────────────┘
 │                                 │ outbox, then Debezium (cart-outbox)
 │ ┌───────────────────────────────▼──────────────────────────────┐
 │ │ Kafka: cart-events, key = cartId, 24 partitions              │
 │ │ bad messages go to cart-events.DLT                           │
 │ └───────────────────────────────┬──────────────────────────────┘
 │ ┌───────────────────────────────▼──────────────────────────────┐   ┌──────────────────────┐
 │ │ cart-activity-processor                  ┌──────────────────┐│──►│ policy-configuration │
 │ │ CartEventListener: batch of 500, newest  │ cart-activity-db ││   │ versioned window +   │
 │ │ CartActivityService: one tx, one timer   │ cart_activity    ││   │ offsets              │
 │ │ AbandonmentDetector: 5 s, SKIP LOCKED    │ abandonment_timer││   │ own policy-db        │
 │ │ IngestMonitor: cutoff = now - lag        │ outbox           ││   └──────────▲───────────┘
 │ │ TimerPartitionJob: daily partitions      └──────────────────┘│              │
 │ └───────────────────────────────┬──────────────────────────────┘              │
 │                                 │ outbox, then Debezium (activity-outbox)     │
 │ ┌───────────────────────────────▼──────────────────────────────┐              │
 │ │ Kafka: cart-abandoned, key = cartId                          │              │
 │ │ bad messages go to cart-abandoned.DLT                        │              │
 │ └───────────────────────────────┬──────────────────────────────┘              │
 │ ┌───────────────────────────────▼──────────────────────────────┐──────────────┘
 │ │ reminder-service                         ┌──────────────────┐│   ┌──────────────────────┐
 └─│ JourneyService: dedupe, guest, holdout   │ reminder-db      ││──►│ experiment-engine    │
   │ JobScheduler: next stage only, fire_at   │ journey          ││   │ own experiment-db    │
   │ JobPoller: 8 threads, SKIP LOCKED, x10   │ scheduled_job    ││   └──────────────────────┘
   │ ReminderDispatcher: truth read, rules    │ dead_job         ││   ┌──────────────────────┐
   │ ContactPolicy: opt-out check (stub)      │ notification,    ││──►│ Order + Consent      │
   │ Jobs: outbox cleanup, daily partitions   │ outbox           ││   │ paid? opted out?     │
   │                                          └──────────────────┘│   └──────────────────────┘
   └───────────────────────────────┬──────────────────────────────┘
                                   │ outbox, then Debezium (reminder-outbox)
   ┌───────────────────────────────▼──────────────────────────────┐
   │ Kafka: reminder-send, key = cartId                           │
   └───────────────────────────────┬──────────────────────────────┘
   ┌ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ▼ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─┐   ┌ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─┐
   │ sender (mock)                                                │─ ►│ Providers            │
   │ ReminderSender: re-checks age, kill switch, cart             │   │ email, push (not     │
   │ NotificationChannel: EmailChannel, PushChannel               │   │ built)               │
   └ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─┘   └ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─┘

 Left arrow = the truth read before each send (reminder-service → cart-service).
```

Each service owns its database and shares no code with the others. The small box inside a service is its database; dashed boxes are mocked or not built. The arrow on the left is the synchronous read on the critical path: the dispatcher checks Cart Service before every reminder, and the sender checks it again right before the send.

### 13.1 cart-service (stand-in for Cart Service)

The source of truth for carts. In production this is the existing Cart Service; I built a small stand-in so the pipeline runs end to end.

| Aspect | Detail |
| --- | --- |
| Owns | cart-db: carts (cart\_id, owner\_type USER / GUEST, owner\_id, status ACTIVE / PURCHASED / CLEARED, version, updated\_at) and outbox (id, aggregate\_type, aggregate\_id, event\_type, payload, created\_at) |
| Input | REST from the shopper: add / update / remove item, link-user (guest logs in), checkout, clear, get cart |
| Output | One outbox row per change, published by Debezium to cart-events. Event types: ITEM\_ADDED, ITEM\_UPDATED, ITEM\_REMOVED, USER\_LINKED, CHECKED\_OUT, CLEARED |
| Key rule | The cart update and its outbox row are written in **one transaction**. If it rolls back there is no row, so no event |
| Concurrency | @Version optimistic lock. A conflicting update or duplicate create returns 409 and the client retries. Tested: 50 parallel writes, only 200 / 409, never 500 |
| Validation | A purchased cart can't change (409). Only a guest cart can be linked to a user. Unknown cart → 404. Bad body → 400 |
| Serves | GET /carts/{id}: status + version, the truth read before every reminder |
| Housekeeping | OutboxCleanupJob deletes outbox rows older than 1 day, hourly. Debezium publishes inserts only, so deletes are never streamed |
| Scale | \~800 writes/s per pod. 3 pods average, 7 peak, 23 in a sale. In production the truth reads would come from a status cache that checkout updates |

### 13.2 Debezium + Kafka (the event backbone)

Every event in the system leaves its service through a transactional outbox and is published by Debezium. No service writes to Kafka directly.

| Aspect | Detail |
| --- | --- |
| Connectors | 3 Postgres connectors in one Connect cluster: cart-outbox, activity-outbox, reminder-outbox. Each runs the Outbox Event Router |
| Routing | aggregate\_type → topic name; aggregate\_id (cartId) → message key; payload → value; event\_type → eventType header |
| Ordering | Key = cartId everywhere, so all events of one cart land on one partition, in order. 24 partitions per topic |
| Guarantee | At-least-once. A Connect restart can resend a few events; every consumer is idempotent (section 8) |
| Why Kafka | Buffers spikes, keeps per-cart order, replays from an offset after a bug. Bandwidth is tiny (< 10 MB/s even in a sale) |
| Risk | If Connect is down, Postgres keeps the WAL in the replication slot and disk grows. Alert on slot lag; heartbeat interval set |

### 13.3 cart-activity-processor (listener + abandonment detector)

Keeps the latest state of every cart and decides when one is abandoned. Detection is identity-blind: every cart gets a timer, guests included.

| Sub-component | What it does |
| --- | --- |
| CartEventListener | Consumes cart-events in batches of up to 500. Parses each message; bad ones go to cart-events.DLT with reason and origin headers. Keeps only the newest version per cart in the batch |
| CartActivityService | One transaction per batch: one SELECT … FOR UPDATE for all carts, batched inserts / updates, old versions ignored. If the cart is ACTIVE and has no timer, inserts one at last\_active + window (debounce: 21 edits = 1 timer) |
| AbandonmentDetector | Every 5 s, claims due timers (FOR UPDATE SKIP LOCKED, oldest first, 500 a batch), locks their carts, and decides: not ACTIVE → drop; edited since → re-arm; idle ≥ window → delete timer + write CartAbandoned to the outbox, one transaction |
| IngestMonitor | cutoff = now − ingest lag, so a late or replayed stream delays detection instead of faking idleness. No events for 2 min → pause detection |
| TimerPartitionJob | Creates timer partitions 8 days ahead (the longest allowed offset is 7 days) and drops empty old ones. A day still holding timers is kept |
| PolicyClient | GET /policy, cached 1 min, falls back to the built-in default (PT30M) |

| Aspect | Detail |
| --- | --- |
| Owns | cart-activity-db: cart\_activity (cart\_id, version, last\_active\_at, status, owner, timer\_pending), abandonment\_timer (due\_at, cart\_id; partitioned by day), outbox |
| Output | cart-abandoned: {cartId, owner, cartVersion, lastActiveAt, abandonedAt, policyVersion}. Idempotency key = cartId + cartVersion |
| Failures | Bad message → DLQ. DB down → batch retried every second, never skipped. A row the DB rejects → batch saved one by one, only the bad one goes to the DLQ |
| Scale | \~3k events/s per pod (measured \~22k/s on a laptop). 2 pods average and peak, 6 in a sale; 6 is the maximum useful (24 partitions ÷ 4 threads) |

### 13.4 policy-configuration

Answers "what are the rules?": the inactivity window and the reminder offsets. One policy for everyone, versioned.

| Aspect | Detail |
| --- | --- |
| Owns | policy-db: policy (version, inactivity\_window, reminder\_offsets, reminders\_enabled, created\_at). Seeded with version 1: PT30M; PT30M, PT1H, PT24H |
| API | GET /policy (latest) · GET /policy/versions/{v} (exact version) · PUT /policy (creates a new version) |
| Rules on update | At least one offset; offsets strictly increasing; every offset ≥ the window and ≤ 7 days (job partitions exist 8 days ahead). Otherwise 400 with the reason |
| Versioning | An update creates a new version; old versions never change. A journey stores the version it started with, so editing the policy never reshuffles reminders already scheduled |
| Kill switch | remindersEnabled = false stops all reminders within about 1 minute, journeys already running included: dispatcher and sender read it from the **current** policy, not from the journey's version. Left out of a PUT, it keeps its value |
| Callers | Detector (window), journey manager (offsets by version), dispatcher and sender (kill switch). Latest cached 1 min; exact versions cached forever, since they're immutable |
| If it's down | Callers use the last value they fetched, or the built-in default. A config outage never stops detection |
| Scale | Almost no load: 2 pods for availability |

### 13.5 experiment-engine

Answers "does this shopper get reminders, and which variant?". Today it runs the holdout: 5% holdout, 95% reminded.

| Aspect | Detail |
| --- | --- |
| Owns | experiment-db: experiment (id, status RUNNING / STOPPED), variant (name, weight, send\_reminders), assignment (experiment\_id, user\_id, variant, send\_reminders, assigned\_at) |
| API | POST /assignments {userId} → {experimentId, variant, sendReminders} · POST /experiments/{id}/stop |
| Bucketing | bucket = hash(experimentId + ":" + userId) mod 100, then walk the variant weights. Stable across restarts. Measured: 4.99% holdout over 1M users |
| Sticky | The first answer is saved in assignment and returned forever, even if weights change later. No rebucketing; the assignment row is the exposure log |
| Unit | userId, not sessionId: one person on two devices or before/after login stays in one group |
| Extending | Message, channel, timing or frequency tests are new variants with send\_reminders = true and a setting the dispatcher reads at send time |
| No experiment running | {experimentId: null, variant: null, sendReminders: true}. So stopping an experiment is **not** a kill switch: new journeys of holdout users would be reminded too |
| If it's down | Journey manager retries every second for up to 5 min (a restart or slow first call never skips the holdout). After that it sends with experimentId = null, so the journey is left out of the analysis. Weak spot: in such a long outage a holdout user can be reminded (section 12). A 409 from concurrent first assignments is retried, not treated as an outage |
| Scale | One call per new journey: \~260/s average, \~2.6k/s in a sale. 2 pods average and peak, 5 in a sale |

### 13.6 reminder-service

Turns each CartAbandoned into at most 3 reminders and makes sure each one is still right when it fires. It holds five components with separate jobs; only the scheduler is cart-agnostic.

**Journey manager** (CartAbandonedListener, JourneyService)

| Situation | Action |
| --- | --- |
| Journey already has cartVersion ≥ event's | Duplicate: ignore |
| Owner is GUEST | Journey INELIGIBLE, no jobs. After login, USER\_LINKED creates a new version and a later CartAbandoned arrives as USER |
| New journey | experiment-engine assign(userId): holdout → HOLDOUT, no jobs (still in the denominator); reminded → ACTIVE, stage 1 job at lastActiveAt + offset 1 |
| Existing ACTIVE / PAUSED (re-abandoned) | Continue at next\_stage at new lastActiveAt + offset; never restart at stage 1 |
| COMPLETED / CANCELLED / HOLDOUT | Ignore |

Policy version and experiment group are fixed per journey. Bad messages go to cart-abandoned.DLT; anything else is retried.

**Scheduler** (JobScheduler, JobPoller, JobHandler, JobPartitionJob): a generic platform component

- "Run job K at time T": scheduled\_job (fire\_at, job\_key, job\_type, payload, attempts), primary key (fire\_at, job\_key), partitioned by day. fire\_at is never updated; a move is delete + insert. A time in the past (replay of old events) becomes "now", because old days may have no partition.
- JobPoller runs every 5 s on 8 threads per pod, claiming due jobs with FOR UPDATE SKIP LOCKED, one transaction per job, and hands each to the JobHandler registered for its type.
- A failing job is retried after 1 min, up to 10 attempts, then moved to dead\_job (job\_key, payload, attempts, error, failed\_at). Replay = insert it back into scheduled\_job.
- No cart code inside, so other journeys (price drops, back-in-stock) can reuse it.

**Dispatcher + suppression engine** (ReminderDispatcher, ContactPolicy): the JobHandler for reminders

1. Lock the journey; read Cart Service on the primary. Unreachable → throw, and the scheduler retries.
2. PURCHASED / CLEARED → SUPPRESSED, journey CANCELLED. Newer version → SUPPRESSED (RESUMED), journey PAUSED.
3. Opted out / no contact → SUPPRESSED, CANCELLED.
4. Next stage already due too (backlog) → SKIPPED\_LATE, move to the next stage.
5. A reminder to this user in the last 30 min (any cart) → move the job to last send + 30 min.
6. Kill switch off → SUPPRESSED (REMINDERS\_OFF). 3 reminders to this user in 24 h → SUPPRESSED (CAPPED). Either way the chain moves to the next stage.
7. (cart, stage) already SENT → drop.
8. Otherwise, one transaction: delete the job, insert notification SENT with its variant, insert outbox reminder-send, and schedule the next stage or mark the journey COMPLETED.

Every decision writes a notification row (SENT, or SUPPRESSED + reason). That gives the guardrail and operational metrics directly.

**Sender** (ReminderSender, NotificationChannel, EmailChannel, PushChannel): mock

- Reads reminder-send with its own consumer group (notification-sender), as a separate service would.
- **Checks again right before the send**, because the event may have waited in the outbox or Kafka: older than 10 min → drop; kill switch off → drop; cart purchased, cleared or changed → drop. Cart Service down → retry until it answers or the event is too old. Drops are logged.
- Strategy pattern: picks the channel by variant (push → PushChannel, otherwise EmailChannel). Adding SMS is one new class.
- Mock channels log "would send" with cart, user, stage, variant and idempotency key. A real channel loads first name + current cart items, renders the versioned template, and calls its provider with the key, behind a rate limit, backoff and circuit breaker.

| Aspect | Detail |
| --- | --- |
| Owns | reminder-db: journey (cart\_id, user\_id, cart\_version, last\_active\_at, status, next\_stage, policy\_version, experiment\_id, variant), scheduled\_job, dead\_job, notification (UNIQUE (cart\_id, stage) WHERE SENT; index (user\_id, created\_at) WHERE SENT), outbox |
| Output | reminder-send: {idempotencyKey = cartId:stage, cartId, userId, stage, experimentId, variant, cartVersion, policyVersion, sentAt} |
| Scale | Job ≈ 8 ms with a cached truth read; \~600 jobs/s per pod at 60% CPU. 2 pods average, 4 peak, 12 in a sale |

### 13.7 Reference

**Kafka topics** (all keyed by cartId, 24 partitions)

| Topic | Producer | Consumer | Carries |
| --- | --- | --- | --- |
| cart-events | cart-service (outbox) | cart-activity-processor | Cart changes with version, status, owner, occurredAt |
| cart-events.DLT | cart-activity-processor | Ops (manual replay) | Unparseable or DB-rejected events + reason and origin headers |
| cart-abandoned | cart-activity-processor (outbox) | reminder-service | CartAbandoned, one per idle period |
| cart-abandoned.DLT | reminder-service | Ops (manual replay) | Unparseable CartAbandoned messages |
| reminder-send | reminder-service (outbox) | sender | "Send reminder N for this cart now", with idempotency key |
| reminder-send.DLT | sender | Ops (manual replay) | Unparseable reminder-send messages |

**REST APIs**

| Service | Endpoint | Used by |
| --- | --- | --- |
| cart-service | POST /carts/{id}/add-item, update-item, remove-item, link-user/{userId}, checkout, clear | Shopper |
| cart-service | GET /carts/{id} | Dispatcher and sender (truth reads) |
| policy-configuration | GET /policy, GET /policy/versions/{v}, PUT /policy | Detector, journey manager, ops |
| experiment-engine | POST /assignments, POST /experiments/{id}/stop | Journey manager, ops |

**Configuration** (defaults)

| Setting | Default | Where |
| --- | --- | --- |
| Inactivity window | 30 min | policy-configuration |
| Reminder offsets | 30 min / 1 h / 24 h from last activity | policy-configuration |
| Holdout | 5% | experiment-engine |
| Detector interval / batch | 5 s / 500 timers | cart-activity-processor |
| Ingest silence before pausing | 2 min | cart-activity-processor |
| Poller interval / threads | 5 s / 8 per pod | reminder-service |
| Job retry | every 1 min, 10 attempts, then dead\_job | reminder-service |
| Cool-down / daily cap | 30 min / 3 per user | reminder-service |
| Kill switch (remindersEnabled) | true | policy-configuration |
| Longest offset | 7 days | policy-configuration |
| Oldest reminder still sent | 10 min after dispatch | reminder-service (sender) |
| Outbox retention | 1 day | every service |
| Attribution window | 7 days | analytics |

**Observability**

| Signal | Alert when | Points to |
| --- | --- | --- |
| cart-events consumer lag | Growing for 5+ min | Detector or cart-activity-db |
| Age of the oldest due job | Above a few minutes | Poller, dispatcher or Cart Service reads |
| Replication slot lag | Growing | Debezium / Kafka down; cart-db disk at risk |
| DLT depth, dead\_job count | Any new entries | Bad data, or a dependency down |
| % suppressed after scheduling | Rising | Window X too short |
| Unsubscribe rate, reminded vs holdout | Clearly above holdout | Turn reminders off (remindersEnabled = false) |
| Reminders sent after purchase | Above \~0 | Truth read or race problem |
