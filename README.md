# ScanPay — Kotlin Android + Ktor + Astra Cassandra

The new project is self-contained in this folder. Open **Kotlin_Scan_Pay** in Android Studio.

The original Java/XML app supplied the navigation, QR scanner, payment confirmation and green Material visual direction. The local checkout of [qr-pay-system](https://github.com/Erick-dev-087/qr-pay-system) at commit `c69783f` supplied the authentication, till/paybill QR and STK/callback contracts. This implementation uses Kotlin on Android and the server, and Astra document collections through the HTTP Data API.

## Implemented

- Customer and merchant registration/login, encrypted Android session storage, JWT role checks and process-local server-side logout revocation.
- Static till/paybill QR codes (customer enters amount) and dynamic bill QR codes (fixed amount).
- Registered-payload validation, camera permission handling, QR image upload and manual QR-content entry.
- QR image preview, PNG sharing, actual file saving and reopening a merchant's saved QRs.
- M-Pesa STK initiation, durable payment requests, read-only payment status recovery and provider receipt verification.
- Merchant revenue and customer spending dashboards, 7/30/90-day charts, categories from merchant category codes and paginated payment history.
- Data API persistence for account, QR and transaction documents. The CQL schema is not used by this implementation.
- No successful-payment inference from timeouts, no real-to-mock fallback, and no invented wallet balance.

## Build and run

Use JDK 17 or newer (Android Studio's bundled JBR works). Android SDK 35 and minimum Android API 28 are used.

PowerShell, from this folder:

```powershell
$env:JAVA_HOME = 'C:/Program Files/Android/Android Studio/jbr'
./gradlew.bat :backend:test :app:assembleDebug
./gradlew.bat :backend:run
```

The APK is `app/build/outputs/apk/debug/app-debug.apk`.

The current default API is `https://scanpay-kyei.onrender.com/api/`. To use a local backend on the Android emulator, build with `-PSCANPAY_API_URL=http://10.0.2.2:5000/api/`. For a physical phone or deployment:

```powershell
./gradlew.bat :app:assembleDebug -PSCANPAY_API_URL=https://your-backend.example/api/
```

Release builds block cleartext HTTP. Use HTTPS for the deployed API. The endpoint must end with `/api/`.

## Astra configuration

Your existing **JSON** `.env` is supported. Conventional dotenv files are also supported; see [.env.example](.env.example). Process environment values override either format. The APK never reads this file.

The server needs an Astra application token, a valid `ASTRA_DATA_API_URL` ending in `/api/json/v1/<namespace>`, and a JWT secret of at least 32 characters. Database ID, region and keyspace settings construct the URL when no explicit URL is supplied. Configure document collections `users`, `vendors`, `qr_codes`, `transactions` and `scan_logs` with appropriate token permissions.

This checkout uses the HTTP Data API, not the native Cassandra Java driver. Secure connect bundles, `ASTRA_AUTO_MIGRATE` and [schema.cql](backend/src/main/resources/schema.cql) do not provision document collections. Database failures return HTTP 503; account creation is acknowledged only after a successful remote save. There is no fallback account store in memory.

Health check: `GET /api/health` checks an actual Data API read.
Run `./gradlew.bat :backend:checkAstra` for a read-only connection check that does not create collections.

History requests cover the past 366 days, with at most 1,000 documents retrieved per owner before date filtering. Analytics includes only confirmed successful payments in the requested range. Dates use Africa/Nairobi. Amounts are whole KES from 1 to 500,000 to match the STK request.

## M-Pesa setup

The default Daraja endpoint is Safaricom's sandbox. A sandbox checkout confirms test request acceptance. Live delivery requires a production M-Pesa Express app and a shortcode provisioned by Safaricom. Configure these on the deployed server:

- `DARAJA_CONSUMER_KEY`, `DARAJA_CONSUMER_SECRET`, `DARAJA_PASSKEY`.
- `DARAJA_APPROVED_SHORTCODES`: the shortcode(s) provisioned for those credentials. A public till number alone does not authorize an STK request. This implementation uses one provisioned credential/passkey set; independent merchant credential sets or an aggregator need a payment-provider extension.
- `PAYMENT_CALLBACK_SECRET`: a random secret with at least 32 characters.
- `DARAJA_CALLBACK_URL`: a public HTTPS URL routed to **this backend**, ending in `/api/payment/stk_callback?secret=<the callback secret>`. A proxy that supplies `X-Callback-Secret` can omit the query parameter. Avoid logging the secret at the proxy.
- `PAYMENT_MODE=daraja` and `DARAJA_BASE_URL=https://api.safaricom.co.ke` for a production deployment.

After redeploying the backend, use a QR for the provisioned merchant and make one authorized low-value payment on an M-Pesa-enabled test phone. Verify that the phone displays the prompt and that ScanPay receives and records the matching M-Pesa receipt through the callback. `/api/health` reports the payment mode. The `daraja` value applies to both Safaricom environments.

The flow is scan → merchant/amount confirmation → STK request → PIN entered in the M-Pesa prompt → callback → confirmed receipt. ScanPay never asks for an M-Pesa PIN.

For paybill merchants, register the paybill **account number** separately from the shortcode. A per-QR reference can override the account; both are limited to 12 characters to avoid silently truncating an STK account.

Callbacks match checkout ID, amount and payer phone. Payment transitions match the expected status in the database update so competing callbacks cannot both change the state. New payment attempts use an Astra transaction document ID derived from the customer's request key. Only the server that confirms the initial insert submits an M-Pesa request. If the server stops between reserving the attempt and linking the provider response, the status stays uncertain for reconciliation. JWT revocations are held in process memory. Merchant payments go directly to M-Pesa.

## Explicit local test mode

Set `PAYMENT_MODE=mock` before starting the backend. No M-Pesa request or prompt is sent. Register a merchant, create a QR, register a customer, scan and initiate payment. Only in this mode, an authenticated customer can complete their own test payment with:

```http
POST /api/payment/simulate_callback
Authorization: Bearer <customer token>
Content-Type: application/json

{"transaction_id":"<payment ID>"}
```

The resulting receipt starts with `TEST-`. The simulation route is absent in Daraja mode. An STK acceptance timeout remains pending/unknown and requires status checking or provider reconciliation; it never becomes a paid receipt.

## API

All paths below start with `/api`. Except registration/login, config/health and the shared-secret callback, endpoints require a bearer JWT.

| Method | Path | Purpose |
|---|---|---|
| POST | /auth/register/user | Customer registration |
| POST | /auth/register/vendor | Merchant registration including shortcode type/account |
| POST | /auth/login | Login |
| POST | /auth/logout | Revoke current JWT |
| POST | /qr/generate | Merchant-only static/dynamic QR |
| POST | /qr/scan | Customer-only registered QR validation |
| GET | /merchant/qr | Merchant's stored QRs |
| POST | /payment/initiate | Customer payment; requires Idempotency-Key header |
| GET | /payment/attempt/{key} | Customer lookup of the original payment attempt by its request key |
| GET | /payment/{id}/status | Payer or recipient payment status |
| POST | /payment/stk_callback | Daraja callback protected by shared secret |
| GET | /user/profile, /merchant/profile | Current account summary |
| GET | /user/transactions, /merchant/transactions | page/per_page history |
| GET | /user/analytics, /merchant/analytics | days-based analytics |

## Verification and remaining integration work

The 2026-11-11 review found that the old health check reported success even after a database failure, and account writes populated an in-memory fallback before attempting persistence. Those paths have been removed. Failed account saves now return an error, and failed email claims are released so registration can be retried.

Registration now displays validation errors, focuses and scrolls to the affected input, displays submission progress and keeps server errors on the form. A longer authentication read timeout accommodates a sleeping hosted server. Launcher resources use the QR mark extracted from `ScanPay_Logo.png`.

`:backend:test` covers QR generation/checksums, callback receipts, invalid amounts/phones, Daraja authentication/rejection/rail selection, Nairobi date-range analytics and failed Data API operations. `:app:testDebugUnitTest` covers phone normalization and password limits. No test sends money. Android screen tests cover the previously silent validation path; run `:app:connectedDebugAndroidTest` with an emulator or phone connected.

The opt-in Astra integration tests are skipped by default. The registration integration test passed against the configured Astra database: customer, till merchant and paybill merchant accounts were saved, retrieved and used to sign in; duplicate registrations returned HTTP 409. Its three temporary accounts were deleted and their absence verified. Earlier claims about native CQL persistence and a fresh native session do not describe this checkout. Live M-Pesa payments have not been verified.

The debug APK build, Android unit tests and lint passed (zero lint errors; warnings remain). Android screen tests compiled but were not run because no phone or emulator was connected. Redeploy the Render backend to apply the server fixes; building the APK does not update the hosted server.

The final complete backend suite passed all 19 tests with integration mode enabled. QR storage and lookup, remote transaction updates, one winner among concurrent confirmations, receipt persistence and analytics were verified against Astra. All fixture records were deleted and their absence verified. The two Android unit tests also passed. The backend distribution is available under `backend/build/install/backend/`.

Live end-to-end M-Pesa verification still requires working Daraja credentials, a public callback, merchant provisioning and an M-Pesa-capable phone. Password-reset email delivery and wallet top-ups are not implemented; their endpoints return 501, and those actions are absent from the current navigation. Production onboarding, provider reconciliation of uncertain requests, rate limits and audit/monitoring infrastructure remain deployment work.

The partial starter previously contained Astra and JWT credentials in source. Those hardcoded defaults have been removed. Rotate the exposed credentials before deployment.

