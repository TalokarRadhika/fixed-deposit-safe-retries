# Fixed Deposit Creation with Safe Retries

A Spring Boot service that opens fixed deposits (FDs) through a bank API **without ever opening a
duplicate FD and without losing the result of a timed-out call**. A small fake bank is built into the
same application (package `fakebank`) and is reached over real HTTP.

> **Verification status (read this first).** The project was written in an environment where Maven
> Central was not reachable, so `mvn test` could **not** be executed there. What *was* verified: all 53
> Java files parse without syntax errors; `application.yml`, `application-test.yml` and `pom.xml` are valid;
> the reference generator, account masker and failure classifier were compiled and run against real JDK
> timeouts and refused connections. Spring wiring and the JUnit suite have **not** been run. Run
> `mvn clean verify` yourself first and fix anything it reports before your interview.

## 1. Requirements
* JDK 21, Maven 3.9+ (or the Maven bundled with STS / IntelliJ / VS Code Java extension)
* Internet access the first time, so Maven can download dependencies

## 2. Technology stack
Java 21, Spring Boot 3.3.5, Maven, Spring Web, Spring Validation (Jakarta Bean Validation), Spring `RestClient`
(on the JDK `HttpClient`), Resilience4j 2.2.0 (circuit breaker + retry), Jackson, Spring Boot Actuator,
JUnit 5, Mockito, AssertJ, Awaitility, `MockRestServiceServer`. No database. Constructor injection only.

## 3. Architecture
```
Customer app ──> DepositController ──> DepositService ──> BankConnector ──> RestClient ──HTTP──> /fake-bank (FakeBankController -> FakeBankService, in memory)
                  (HTTP + status)      (business flow)    (HTTP + breaker     (timeouts)
                                                           + status retry)
```
The deposit service never calls fake-bank Java classes; it only uses HTTP, like a real external bank.

### Request flow for `POST /v1/deposits`
1. Controller validates headers + body (400 on problems).
2. Service builds `transactionRef = "FD" + first 18 hex chars of UUID.nameUUIDFromBytes(clientId + ":" + key)`.
3. Connector asks the bank `GET /transactions/{ref}`.
   * Found -> return that result (create is **not** called).
   * Not found (404) -> connector calls `POST /fd` **once**.
4. Create timed out -> `202 PENDING`. The caller retries with the same key; step 3 then finds the recorded result.

## 4. Package structure
```
com.eightbyte.fixeddeposit
├── FixedDepositApplication
├── controller/   DepositController
├── service/      DepositService, TransactionReferenceGenerator
├── connector/    BankConnector, BankFailureClassifier, dto/ (BankCreateFdRequest, BankTransactionResponse)
├── config/       BankProperties, DepositProperties, BankClientConfig (RestClient, CircuitBreaker, Retry)
├── dto/          CreateDepositRequest, DepositResponse, ApiErrorResponse, FieldErrorDetail, DepositStatus, RejectType
├── exception/    FdServiceException + subclasses, GlobalExceptionHandler
├── validation/   @ValidDepositAmount, DepositAmountValidator
├── logging/      RequestSummaryLoggingFilter, RequestLogContext
├── actuator/     BankCircuitBreakerEndpoint
├── util/         AccountMasker
├── constants/    ReasonCodes, HeaderNames
└── fakebank/     config/, controller/, service/, dto/      (independent "external bank")
```

## 5. Import into STS (Spring Tools)
1. Use STS 4.21+ (needs Java 21 support) and make sure a **JDK 21** is registered: *Window > Preferences > Java > Installed JREs*.
2. *File > Import > Maven > Existing Maven Projects*, choose the project folder, *Finish*. Wait for dependencies to download.
3. If you see errors: right-click project > *Maven > Update Project* (Alt+F5), tick *Force Update*.
4. Run: right-click `FixedDepositApplication` > *Run As > Spring Boot App* (or use the Boot Dashboard).
5. Tests: right-click the project > *Run As > JUnit Test*.
(IntelliJ: *Open* the `pom.xml` as project. VS Code: open the folder with the Java + Spring Boot extension packs.)

## 6. Configuration (`src/main/resources/application.yml`)
| Key | Default | Meaning |
|---|---|---|
| `bank.base-url` | `http://localhost:8080/fake-bank` | Where the bank lives |
| `bank.connect-timeout` | `1000ms` | Time allowed to open the connection |
| `bank.read-timeout` | `2000ms` | Time allowed to wait for the answer (assignment: 2 s) |
| `bank.circuit-breaker.failure-threshold` | `5` | Failed bank calls in a row before opening |
| `bank.circuit-breaker.wait-duration-in-open-state` | `30s` | How long the breaker stays open |
| `bank.status-read-retry.max-attempts` | `2` | 1 try + 1 retry, status reads only |
| `deposit.min-amount` | `10` | Minimum deposit amount |
| `fake-bank.slow-response-delay` | `5s` | Delay of the amount-999 "slow bank" |

## 7. Run and test
```bash
mvn clean verify          # compile + all tests
mvn spring-boot:run       # start on http://localhost:8080
mvn test -Dtest=DepositScenariosTest   # only the scenario tests
```
Integration tests use the `test` profile (`application-test.yml`): read timeout 1 s and slow-bank delay 3 s so they run quickly.

## 8. Sample calls (scenarios 1, 4, 5)
**Scenario 1: success**
```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H "Content-Type: application/json" -H "Idempotency-Key: key-1" -H "X-Client-Id: novio" \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":25000,"tenureMonths":12}'
```
`200`
```json
{"transactionRef":"<20 chars>","status":"SUCCESS","fdAccountNumber":"FD9000001234","reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}
```
**Scenario 4: slow bank (amount 999) – answers after ~2 s with 202**
```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H "Content-Type: application/json" -H "Idempotency-Key: key-4" -H "X-Client-Id: novio" \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":999,"tenureMonths":12}'
```
`202`
```json
{"transactionRef":"<20 chars>","status":"PENDING","fdAccountNumber":null,"reasonCode":null,"maskedSourceAccount":"XXXXXXXX7890"}
```
**Scenario 5: retry with the same key – `200`, SUCCESS, found through the status API, no second FD**
```bash
curl -i -X POST http://localhost:8080/v1/deposits \
  -H "Content-Type: application/json" -H "Idempotency-Key: key-4" -H "X-Client-Id: novio" \
  -d '{"customerRef":"CUST-1001","sourceAccount":"501234567890","amount":999,"tenureMonths":12}'
```
Other useful calls: `GET /v1/deposits/{transactionRef}`, `GET /fake-bank/transactions/{ref}`,
`GET /actuator/bankcircuitbreaker`.

### Error shape (all errors)
```json
{"reasonCode":"BANK_UNAVAILABLE","message":"Bank system is unavailable","rejectType":"SOFT","transactionRef":"FD...","errors":[]}
```
Validation: `400`, `reasonCode: VALIDATION_ERROR`, `rejectType: HARD`, `errors: [{"field":"tenureMonths","message":"tenureMonths must be between 6 and 60"}]`.

## 9. Scenario -> test map
All in `src/test/java/.../integration/DepositScenariosTest` (named `scenarioNN_...`), except 11 (`SensitiveDataLoggingTest`).
Supporting tests: `DepositServiceTest` (Mockito), `BankConnectorTest` (no retry of create, breaker, status retry), `FakeBankApiTest`,
`CircuitBreakerEndpointTest`, `TransactionReferenceGeneratorTest`, `AccountMaskerTest`, `ConfigurationDefaultsTest`.

## 10. Assumptions and design decisions
* **Status first, create second.** Every create request asks the bank about its `transactionRef` first. The service stores nothing.
* **Create is never retried** (no retry object is applied to it; the JDK HttpClient does not replay POSTs either).
* **Timeout of the create call => 202 PENDING.** Any create failure other than "could not connect" leaves the outcome unknown, so it is also PENDING. A failed *connection* proves the bank saw nothing, so it is 503.
* **Status read timeout => 503**, not PENDING: nothing was created.
* **Status reads are retried once, on connection failure only.** Not on 503 and not on a read timeout.
* **Circuit breaker:** Resilience4j, count-based window of 5 that needs 100% failures = "5 failed calls in a row". 503, timeouts and connection failures count. A status 404 is *neutral* (ignored): otherwise the routine pre-check of each request would be a "success" and the breaker could never open in scenario 7. While open, every bank call (status and create) is rejected immediately with 503.
* A status **GET** response contains no account number (the bank's status reply has none and we store nothing), so `maskedSourceAccount` is `null` there. For a POST retry it is taken from the retry's own request.
* `409 DUPLICATE_TRANSACTION` on create (a race) makes the service read the existing transaction from the bank.
* Money is a `BigDecimal`; it must be a whole number (`25000.0` is accepted, `25000.5` rejected) and >= `deposit.min-amount`.
* One log line per `/v1` request: `transactionRef`, `outcome`, `httpStatus`, `timeTakenMs`. No headers, bodies or account numbers; records override `toString()` to mask the account.
* `INSUFFICIENT_FUNDS` is a *business result* (200, FAILED), not an HTTP error.

## 11. Known limitations
* The same key with a **different** body returns the original result: with no storage the service cannot compare bodies.
* `clientId + ":" + key` is ambiguous if a client id contains `:` (`"a:b"+"c"` equals `"a"+"b:c"`). Client ids should not contain a colon.
* 18 hex characters of an MD5-based UUID (version nibble is fixed) leave about 68 random bits. A collision is extremely unlikely, not impossible.
* Circuit breaker state and the fake bank's records are in memory and per instance. Several instances each have their own breaker.
* In production the bank, not this service, must enforce uniqueness of `transactionRef` (the fake bank does).

## 12. What if two identical requests arrive at exactly the same time?
Both can ask the bank for the status, both get 404, and both can call create with the same `transactionRef`.
This service does not stop that (it keeps no state and takes no lock) and does not need to: **the bank is the lock**.
The bank's atomic uniqueness check (the fake bank uses `ConcurrentHashMap.putIfAbsent`) lets exactly one create win; the other gets `409 DUPLICATE_TRANSACTION`.
The service turns that 409 into a status read and returns the winner's result, so both callers see the same FD and only one FD exists.
With a real bank that does *not* guarantee uniqueness, the fix would be a shared lock or "claim" per `transactionRef`
(for example a Redis `SET NX` or a database unique key) taken before calling create.
