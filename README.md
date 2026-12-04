# cart-recovery

Abandoned cart recovery: detect carts that go idle, schedule up to three reminders (30 min / 1 h / 24 h after the last activity), and cancel them when the shopper buys, clears the cart, or comes back.

Event-driven, Java 21 + Spring Boot, Postgres, Kafka, Debezium (transactional outbox). The actual send is mocked; a fake-clock verifier runs the whole pipeline and checks which reminders fire.

## Docs

- [Case study write-up (PDF)](docs/Abandoned%20Cart%20Recovery%20-%20Case%20Study.pdf), same content as [CASE-STUDY-ANSWER.md](docs/CASE-STUDY-ANSWER.md)
- [High-level design](docs/HIGH-LEVEL-DESIGN.md)
- Sequence diagrams in [docs/diagrams](docs/diagrams) (paste into https://sequencediagram.org): happy path, cancel on purchase, resume and re-abandon, guest path, failures

## Services

| Module | Port | DB (host port) | Consumes | Produces |
|---|---|---|---|---|
| cart-service | 8080 | cart (15432) | REST | `cart-events` (outbox) |
| cart-activity-processor | - | cart_activity (15433) | `cart-events` | `cart-abandoned` (outbox) |
| policy-configuration | 8081 | policy (15434) | REST | - |
| experiment-engine | 8082 | experiment (15435) | REST | - |
| reminder-service | - | reminder (15436) | `cart-abandoned`, `reminder-send` | `reminder-send` (outbox) |
| pipeline-verifier | - | - | `cart-abandoned`, `reminder-send` | drives cart-service + fake clock |

Each service has its own database and no shared code. `reminder-service` also contains the mock sender (package `sender`), which reads `reminder-send` with its own consumer group.

## Run

Needs Docker and JDK 21.

```bash
./gradlew build -x test

# one image per service (Spring Boot buildpacks, no Dockerfile)
for m in policy-configuration experiment-engine cart-service cart-activity-processor reminder-service; do
  ./gradlew :${m}:bootBuildImage --imageName=cart-recovery/${m}:latest
done

docker compose up -d   # Kafka, Postgres per service, Debezium + 3 connectors, the 5 services, tools
```

Rebuild one service after a change:

```bash
./gradlew :reminder-service:bootBuildImage --imageName=cart-recovery/reminder-service:latest && docker compose up -d reminder-service
```

Try it by hand:

```bash
curl -X POST localhost:8080/carts/c1/add-item -H 'Content-Type: application/json' \
     -d '{"ownerType":"USER","ownerId":"u-1"}'
```

## Fake-clock verifier

The services read "now" from an injected `Clock`. With `APP_FAKE_CLOCK_FILE` set (docker-compose does this), they add the offset in `./build/fake-clock.offset` to real time. The verifier moves that offset forward, drives six carts through the real pipeline, and checks what comes out of Kafka at each step.

```bash
java -jar pipeline-verifier/build/libs/pipeline-verifier.jar   # exit code 0 = all steps pass
```

About 25 hours of fake time runs in a few minutes. Afterwards, reset the clock:

```bash
rm build/fake-clock.offset && docker compose restart cart-service cart-activity-processor reminder-service
```

## Watching it

| Tool | URL | Use |
|---|---|---|
| Kafka UI | http://localhost:8090 | topics `cart-events`, `cart-abandoned`, `reminder-send` (live mode), consumer lag, the Debezium connectors |
| Adminer | http://localhost:8091 | Postgres, user `app` / password `app`; servers `cart-db`, `cart-activity-db`, `policy-db`, `experiment-db`, `reminder-db` |
| Dozzle | http://localhost:8092 | logs of every container (the mock sender logs `[EMAIL]` / `[PUSH] would send ...`) |
