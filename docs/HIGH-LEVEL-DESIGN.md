# High-level design - Abandoned Cart Recovery

Sections 5 and 13 of [CASE-STUDY-ANSWER.md](CASE-STUDY-ANSWER.md), the same text as the PDF. The reasoning behind each choice is in the other sections there.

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
