# Fixed Deposit Creation with Safe Retries

A Spring Boot REST API application that creates Fixed Deposits (FDs) through a bank API while preventing duplicate transactions and safely handling request timeouts.
## Architecture
```
Customer app ──> DepositController ──> DepositService ──> BankConnector ──> RestClient ──HTTP──> /fake-bank (FakeBankController -> FakeBankService, in memory)
                  (HTTP + status)      (business flow)    (HTTP + breaker     (timeouts)
                                                           + status retry)
```
The project includes a Fake Bank API that simulates bank responses and communicates with the main application through HTTP.

## Features

- Create Fixed Deposits using REST APIs.
- Prevent duplicate FD creation using Idempotency Keys.
- Generate deterministic transaction references.
- Check bank transaction status before creating a new FD.
- Handle timeouts safely using the `PENDING` status.
- Retry requests safely without creating duplicate deposits.
- Implement Circuit Breaker using Resilience4j.
- Validate request headers and input data.
- Mask account numbers in responses and logs.
- Provide deposit status and Circuit Breaker monitoring APIs.

## Technology Stack

- Java 21
- Spring Boot 3.3.5
- Spring Web and Spring Validation
- Spring RestClient
- Maven
- Resilience4j 2.2.0
- JUnit 5 and Mockito
- Spring Boot Actuator

## Architecture

```text
Customer Application
        |
        v
DepositController
        |
        v
DepositService
        |
        v
BankConnector
        |
        v
RestClient (HTTP)
        |
        v
Fake Bank API
        |
        v
FakeBankController
        |
        v
FakeBankService
```

The main application communicates with the Fake Bank through HTTP requests, simulating an external banking service.

## Project Structure

```text
com.eightbyte.fixeddeposit
│
├── controller
├── service
├── connector
├── config
├── dto
├── exception
├── validation
├── logging
├── actuator
├── util
├── constants
└── fakebank
    ├── config
    ├── controller
    ├── service
    └── dto
```

## API Endpoints

| Method | Endpoint                                   | Description |
| POST   | `/v1/deposits`                             | Create a fixed deposit |
| GET    | `/v1/deposits/{transactionRef}`            | Get deposit status |
| GET    | `/fake-bank/transactions/{transactionRef}` | Check bank transaction status |
| GET    | `/actuator/bankcircuitbreaker`             | Check Circuit Breaker state |

### Create Deposit

**POST** `/v1/deposits`

**Request Headers:**

```text
Content-Type: application/json
Idempotency-Key: key-1
X-Client-Id: novio
```

**Request Body:**

```json
{
  "customerRef": "CUST-1001",
  "sourceAccount": "501234567890",
  "amount": 25000,
  "tenureMonths": 12
}
```

**Successful Response (200 OK):**

```json
{
  "transactionRef": "FD123456789012345678",
  "status": "SUCCESS",
  "fdAccountNumber": "FD9000001234",
  "reasonCode": null,
  "maskedSourceAccount": "XXXXXXXX7890"
}
```

## Important Business Logic

1. Generate a deterministic transaction reference using the client ID and idempotency key.
2. Check the bank for an existing transaction before creating a new FD.
3. If the transaction exists, return its existing result.
4. If the transaction does not exist, call the bank's create API once.
5. If the create request times out, return `202 PENDING`.
6. When the client retries with the same key, check the bank status again instead of immediately creating another FD.

## Important Scenarios

| Scenario                                     | Expected Response 

| Successful FD creation                       | 200 SUCCESS 
| Duplicate request with same key              | Existing transaction returned 
| Insufficient funds (amount 13)               | 200 FAILED  
| Bank timeout (amount 999)                    | 202 PENDING 
| Retry after timeout                          | 200 SUCCESS, if bank recorded the FD 
| Bank unavailable (amount 500)                | 503 BANK_UNAVAILABLE 
| Invalid request                              | 400 VALIDATION_ERROR 
| Unknown transaction                          | 404 NOT_FOUND 
| Five consecutive bank failures               | Circuit Breaker OPEN 

## Configuration

Configuration is maintained in:

`src/main/resources/application.yml`

Important properties:

- Bank API URL
- Connection timeout: 1000 ms
- Read timeout: 2000 ms
- Circuit Breaker failure threshold: 5
- Circuit Breaker open duration: 30 seconds
- Minimum deposit amount: 10
- Fake Bank slow response delay: 5 seconds

## How to Run

**Prerequisites:**

- JDK 21
- Maven 3.9+
- Spring Tool Suite (STS) or another Java IDE

**Clone the repository:**

```bash
git clone <your-repository-url>
```

**Run the application:**

```bash
mvn spring-boot:run
```

Alternatively, import the project as an existing Maven project in STS and run `FixedDepositApplication.java` as a Spring Boot App.

**Run automated tests:**

```bash
mvn clean verify
```

## Testing

The project contains unit tests and integration tests covering:

- Deposit creation and validation
- Idempotency and duplicate prevention
- Timeout handling
- Bank failure handling
- Status API retry behavior
- Circuit Breaker functionality
- Fake Bank API responses
- Account number masking
- Transaction reference generation

**Latest local test results:**

| Metric                          | Result |

| Main Java source files compiled | 42 |
| Test Java source files compiled | 11 |
| Total automated tests           | 63 |
| Passed                          | 63 |
| Failed                          | 0 |
| Errors                          | 0 |
| Skipped                         | 0 |

**Build Status: BUILD SUCCESS**


**Project:** Fixed Deposit Creation with Safe Retries  
**Backend:** Java | Spring Boot | REST APIs | Resilience4j
