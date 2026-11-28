# Fixed Deposit Creation with Safe Retries

A Spring Boot service that opens fixed deposits (FDs) through a bank API **without ever opening a
duplicate FD and without losing the result of a timed-out call**. A small fake bank is built into the
same application (package `fakebank`) and is reached over real HTTP.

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

## Assumptions and Design Decisions

- Check bank transaction status before creating an FD.
- Never automatically retry FD creation; return `202 PENDING` on timeout.
- Retry status requests once on connection failure.
- Use idempotency keys and Circuit Breaker to handle duplicate requests and bank failures.
- Mask sensitive information in logs and validate all deposit requests.
