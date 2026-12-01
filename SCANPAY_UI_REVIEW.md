# ScanPay Android UI and UX review

## Implementation status

The findings below describe the original screens. The revised Android app and backend now implement the checkout, scanner, receipt, merchant QR, and onboarding fixes.

| Priority | What changed |
| --- | --- |
| P0 | Checkout displays the recipient, Paybill account, amount, and M-Pesa prompt number. Payment states have distinct actions, and History can recover attempts using a read-only lookup. The server reserves each attempt in Astra before contacting M-Pesa. |
| P1 | Scanner errors stay visible with upload and camera recovery actions. The merchant dashboard shows recent payments above revenue. Saved fixed-amount QRs retain their amount, and receipts show the recorded confirmation time and a copyable receipt number. |
| P2 | Customer home prioritizes Scan & Pay and Payment history. Merchant setup distinguishes the Paybill number from the account number and flags payment readiness before QR sharing. Sign-in and dashboard failures give users a visible next action. |

The primary action color pairs measure **6.47:1** in light mode and **9.17:1** in dark mode. These ratios are calculated from the configured colors. The mock integration test passed against Astra. It generated and rescanned a fixed-amount Paybill QR, checked recovery by key, and confirmed that simultaneous submissions yielded one payment with the same receipt and confirmation time on both sides. [Action colors](app/src/main/res/values/colors.xml) · [Dark action colors](app/src/main/res/values-night/colors.xml) · [Mock integration test](backend/src/test/kotlin/com/scanpay/server/routes/PaymentMockFlowIntegrationTest.kt)

Deploy the updated backend with the Android build so the app can use the new recovery endpoint and QR and receipt fields. The manual device and live M-Pesa checks below still need a connected device and a configured M-Pesa environment. [Build and payment setup](README.md)

## Verdict

**Fix checkout and receipts first.** In the saved payment screenshot, ScanPay shows a server configuration message to the customer and puts dark-green text on a blue **Check payment status** button. The screen makes it difficult to answer the two questions that matter most after tapping Pay. Did the payment go through? What should I do now? [Payment screenshot](Screenshot_20261126-090859.png)

This review is based on the saved dark-mode checkout screenshot and the current Android layouts, app code, and relevant payment code. The screenshot confirms the visual issues on that screen. The other findings come from code inspection. No Android device or emulator was connected, and a live M-Pesa payment was not run. The project README also lists live M-Pesa verification as outstanding. [Project README](README.md)

## What ScanPay solves

Customers can scan a participating merchant’s QR instead of typing a till number, Paybill account, and, for a fixed bill, the amount. Merchants can prepare a QR for a specific sale and match a confirmed M-Pesa receipt to that sale. The existing scanner supports camera and image input, and the merchant flow supports generating, saving, sharing, and reopening QRs. [Project README](README.md) · [QR scanner](app/src/main/java/com/scanpay/app/ui/scanner/QRScannerActivity.kt) · [Merchant QR generator](app/src/main/java/com/scanpay/app/ui/merchant/QRGeneratorActivity.kt)

**Fixed-amount checkout is the strongest use case to test first.** Safaricom already offers QR payments. ScanPay requires an account before scanning and accepts QR payloads registered with its own backend. For a new customer at the counter, installing or registering can outweigh the time saved by scanning. Make QR compatibility clear and measure the first payment and a repeat payment separately. Compare both with the merchant’s usual M-Pesa flow. [Safaricom app listing](https://play.google.com/store/apps/details?id=com.safaricom.mpesa.lifestyle) · [App entry point](app/src/main/java/com/scanpay/app/ui/splash/SplashActivity.kt) · [QR validation](backend/src/main/kotlin/com/scanpay/server/routes/QRRoutes.kt)

## P0 · Checkout and payment recovery

### 1. Give every payment state a clear outcome and next action

**Finding.** The screenshot shows the configuration key name `PAYMENT_CALLBACK_SECRET` in customer-facing copy. The server can reject a payment before sending an M-Pesa request, but the app treats exceptions during initiation as pending. When the app has no transaction ID, **Check payment status** calls initiation again using the saved request key. A pending attempt is also difficult to recover after leaving checkout because History provides read-only details. [Payment screenshot](Screenshot_20261126-090859.png) · [Payment state handling](app/src/main/java/com/scanpay/app/ui/payment/PaymentViewModel.kt) · [Payment route](backend/src/main/kotlin/com/scanpay/server/routes/PaymentRoutes.kt) · [History](app/src/main/java/com/scanpay/app/ui/history/HistoryActivity.kt)

**Potential fix.** Map server responses to explicit payment states and keep configuration details in server logs. Use the payment ID or original attempt key to recover the same attempt after an interruption. Give pending and uncertain payments a status action in History. The code already requires an M-Pesa receipt before showing success. Preserve that behavior. [Payment state handling](app/src/main/java/com/scanpay/app/ui/payment/PaymentViewModel.kt)

| State | Suggested heading and message | Main action |
| --- | --- | --- |
| Ready | **Confirm payment.** Review the recipient and amount. | **Pay KES 100 with M-Pesa** |
| Sending | **Requesting an M-Pesa prompt…** | Show progress and disable repeated submission. |
| Prompt sent | **Waiting for M-Pesa.** Enter your PIN in the M-Pesa prompt on your phone. | Check automatically and let the customer return to the attempt from History. |
| Unavailable before sending | **Payment unavailable.** We couldn’t send an M-Pesa request. | **Back** or **Try again** when the cause is recoverable. |
| Delayed or uncertain | **We’re still checking your payment.** Check your M-Pesa messages before paying again. | **Check payment status** for the same attempt. |
| Confirmed failure or cancellation | **Payment failed** or **Payment cancelled.** Show a short, actionable explanation when available. | **Try again** when the provider has confirmed a final outcome. |
| Confirmed success | **Paid.** Show the confirmed amount, merchant, and M-Pesa receipt. | **View receipt** or **Done**. |

- [ ] Map a definite setup or provisioning failure to **Payment unavailable** and show the correct recovery action.
- [ ] Keep the payment attempt recoverable after leaving checkout, reopening the app, or losing connectivity. Check repeated taps and verify that a status check cannot initiate a second payment.
- [ ] Verify same-attempt recovery across server restarts before live use. The revised payment-key reservation is stored in the transaction document. [Payment key reservation](backend/src/main/kotlin/com/scanpay/server/repository/TransactionRepository.kt)
- [ ] Confirm that timeouts stay pending or uncertain and that **Paid** appears only with a verified receipt.

### 2. Make recipient and amount the most readable information

**Finding.** The generic store icon occupies a large part of the merchant card. The amount receives two labels, and a large spacer separates the status message from the action. The customer’s phone appears inside the merchant card as simply “M-Pesa.” The confirmation screen also omits the Paybill account or reference that the payment uses. The app accepts whole KES amounts, while the amount field offers decimal input. [Payment screenshot](Screenshot_20261126-090859.png) · [Checkout layout](app/src/main/res/layout/activity_payment_confirmation.xml) · [Checkout activity](app/src/main/java/com/scanpay/app/ui/payment/PaymentConfirmationActivity.kt) · [Payment route](backend/src/main/kotlin/com/scanpay/server/routes/PaymentRoutes.kt)

**Potential fix.** Use a compact, left-aligned summary. Show the merchant name, then the till number or Paybill number and account reference. Put the amount on its own line with one currency format across checkout, History, and receipts. Label the customer’s phone **M-Pesa prompt number**. Display a fixed bill as a read-only amount, and use a whole-number input for reusable QRs. Place the status beside the payment action and keep the action reachable when the keyboard is open.

- [ ] A customer can read back the merchant, amount, and prompt number before tapping Pay. Paybill users can also read back the account reference that will be attached to the payment.
- [ ] Fixed-amount and customer-entered payments are visually distinct. Validation appears next to the amount field and explains how to correct it.

### 3. Fix contrast and unify the visual system

**Finding.** The dark-green text on the blue checkout action measures approximately **1.8:1** in the screenshot. Android recommends **4.5:1** for text of that size. The checkout and receipt back controls are **32 dp** and **22 dp** in their layouts, below the **48 dp** touch-target recommendation. The app also mixes a navy night theme with green buttons and separate scanner colors. The light-mode receipt uses bright green for the amount on a near-white surface, which warrants a contrast check on-device. [Payment screenshot](Screenshot_20261126-090859.png) · [Night theme](app/src/main/res/values-night/themes.xml) · [Checkout layout](app/src/main/res/layout/activity_payment_confirmation.xml) · [Receipt layout](app/src/main/res/layout/activity_payment_success.xml) · [Android accessibility guidance](https://developer.android.com/guide/topics/ui/accessibility/apps)

**Potential fix.** Use one Material primary button style with paired background and label colors for each theme. Give primary actions sentence-case labels and consistent height and spacing. Use green for primary actions and selected accents, and give payment amounts and account details a high-contrast text color. Use the same heading hierarchy and corner treatment across scan, checkout, and receipt. Keep decorative items subordinate to the task.

- [ ] Verify text and control contrast in light and dark mode, including default, pressed, disabled, and error states where applicable.
- [ ] Give interactive controls at least a **48 × 48 dp** touch area and meaningful TalkBack labels. Announce payment state changes so they are available to screen-reader users.
- [ ] Test a compact phone, a larger font setting, keyboard open and closed, and gesture and three-button navigation. The app targets API 35, so verify Android 15 system-bar insets around the scanner controls and payment button. [Android build settings](app/build.gradle.kts) · [Android edge-to-edge guidance](https://developer.android.com/develop/ui/views/layout/edge-to-edge)

## P1 · Scanner, receipts, and merchant workflow

### 4. Explain what the scanner can read and help users recover

**Finding.** “Pay instantly” skips over merchant verification and the M-Pesa prompt. “Enter Code Manually” opens a dialog that expects raw ScanPay QR contents, which is easy to mistake for a till or Paybill input. The rotated “Recent Scans” chip has no action, and “Trusted by 2M+ users” is hardcoded. Camera denial and many scan failures are announced only in temporary messages. The current scanner code already includes flashlight availability and on/off feedback. [Scanner layout](app/src/main/res/layout/activity_qr_scanner.xml) · [Scanner copy](app/src/main/res/values/strings.xml) · [Scanner behavior](app/src/main/java/com/scanpay/app/ui/scanner/QRScannerActivity.kt)

**Potential fix.** Lead with **Scan a merchant’s ScanPay QR** and call the fallback **Upload QR image**. If raw entry is useful to customers, label it **Paste QR contents** and explain where to get them. Remove “Recent Scans” until it opens a working destination, and remove the user-count claim unless you can substantiate it. Keep a visible **Checking QR…** state and give unsupported QR, unreadable image, camera denial, and connection failure their own recovery messages.

- [ ] A customer with camera permission denied or no usable camera can reach image upload and continue.
- [ ] A valid ScanPay QR opens checkout once. A QR from an unsupported source explains which codes ScanPay accepts and offers a way back to scanning or upload.

### 5. Make receipts useful at the counter and after checkout

**Finding.** The merchant dashboard places the revenue chart ahead of payment history. In History, a payment without a receipt can say “Awaiting confirmation” even when it failed, and pending or failed rows still use the same plus or minus amount prefix as completed payments. The success screen combines the M-Pesa receipt and internal ID under one label, uses the current phone time as the receipt time, and includes bottom tabs without handlers in the success activity. [Merchant dashboard](app/src/main/res/layout/activity_merchant_main.xml) · [History details](app/src/main/java/com/scanpay/app/ui/history/HistoryActivity.kt) · [Transaction rows](app/src/main/java/com/scanpay/app/adapters/TransactionAdapter.kt) · [Receipt activity](app/src/main/java/com/scanpay/app/ui/payment/PaymentSuccessActivity.kt) · [Receipt layout](app/src/main/res/layout/activity_payment_success.xml)

**Potential fix.** Put **Recent payments** above the merchant chart, with an obvious route to all payments. Use readable status labels and show whether an amount was paid, is pending, or belongs to a failed attempt. Use the recorded confirmation time on the receipt. Label the M-Pesa receipt number separately from the internal payment ID, and make the receipt number easy to copy. Use **Done** and a working **View payment history** action on the receipt screen.

- [ ] A merchant can find a just-confirmed payment from the dashboard or History and match it by amount, reference, and M-Pesa receipt number.
- [ ] The customer and merchant see the same recorded receipt and confirmation time for the same payment. A failed or cancelled payment has a matching label, and a pending payment has a status action.

### 6. Make creating and reopening a QR predictable

**Finding.** The merchant chooses between “Static” and “Dynamic.” A freshly generated fixed-amount QR shows its amount, but reopening it can show “Customer enters amount” if it has no reference. The saved list does not show the fixed amount, so two bills of the same type can be hard to distinguish. [Merchant QR layout](app/src/main/res/layout/activity_qr_generator.xml) · [Saved QR logic](app/src/main/java/com/scanpay/app/ui/merchant/QRGeneratorActivity.kt)

**Potential fix.** Use **Reusable QR** with the explanation “Customer enters the amount” and **Fixed-amount QR** with “Customer pays the amount you set.” Show the saved amount for every fixed QR and show till or Paybill information and the reference where applicable. Place **Share QR** and **Save image** next to the preview.

- [ ] A fixed-amount QR shows the same amount immediately after creation, after reopening from the saved list, and on the customer’s checkout screen.
- [ ] A merchant can tell two saved QRs apart and share or save the intended one.

## P2 · First use and dashboard polish

**Finding.** Customer home puts the 30-day spending card above **Scan & Pay**, and full payment history sits behind **View all**. Merchant setup exposes “Merchant Category Code (MCC)” alongside the till and Paybill setup fields. Login connection and server errors use temporary messages, while registration already has persistent feedback. [Customer home](app/src/main/res/layout/activity_main.xml) · [Registration layout](app/src/main/res/layout/activity_register.xml) · [Registration behavior](app/src/main/java/com/scanpay/app/ui/auth/RegisterActivity.kt) · [Login behavior](app/src/main/java/com/scanpay/app/ui/auth/LoginActivity.kt)

**Potential fix.** Make **Scan & Pay** the first obvious action on customer home and give **Payment history** a clear route. Keep spending and revenue reports available for people looking for them. In merchant setup, ask for payment method first, then show only the relevant till or Paybill fields. Use **Business category** and familiar examples for category selection. Show actionable sign-in and dashboard errors alongside the affected content, with retry where applicable.

- [ ] Observe a new customer starting from the first screen and a returning customer starting from home. Record the time, where they hesitate, and whether either asks for help.
- [ ] Observe a merchant registering for both till and Paybill flows. Verify the distinction between a Paybill number and its account reference, and show payment-readiness issues during merchant setup, before the merchant shares a QR.

## Verification before release

| Scenario | Expected result |
| --- | --- |
| Reusable till QR and fixed-amount Paybill QR | Correct merchant, account reference when applicable, amount, and prompt number. The fixed amount stays the same across the saved QR and checkout. |
| Definite setup failure, cancelled prompt, provider rejection | Each has a distinct message and a useful next action. A setup failure never tells the customer to wait for a prompt. |
| Slow connection, timeout, repeated taps, app reopened | The app recovers the original attempt. A late confirmation can be found in History. The customer can tell when to wait and when a new attempt is appropriate. |
| Confirmed payment and receipt | Customer and merchant can independently locate and match the M-Pesa receipt, amount, reference when present, and recorded confirmation time. |
| Camera denied, unreadable image, unsupported QR | The scanner keeps image upload available and explains how to recover. |
| Light and dark modes, larger text, TalkBack, compact screen | The amount, recipient, status, and primary action stay readable and reachable throughout checkout. |

- [ ] Run the screen and state checks in the project’s explicit mock payment mode first. Label mock receipts **Test payment** in the UI so reviewers can identify them at a glance. [Mock payment setup](README.md)
- [ ] Run the complete payment flow in a configured M-Pesa environment with an eligible merchant, a phone that can receive the prompt, and a working callback before treating the flow as ready for live payments. [M-Pesa setup](README.md)
- [ ] Ask a customer and a merchant to complete one fixed-amount sale without coaching. Repeat with a cancelled prompt and a delayed confirmation. Both people should correctly say what happened, what to do next, and how to find the receipt.
