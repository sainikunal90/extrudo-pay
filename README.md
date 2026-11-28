# Extrudo Pay

An Android app for the shop owner's phone. It reads Paytm's "payment received" notifications (and, optionally, UPI credit SMS from the bank) and reports each payment to the [Extrudo](https://github.com/sainikunal90/extrudo) order script. The script matches the amount to the waiting order and marks it Paid, and the customer's checkout page shows "Payment successful" within a few seconds.

The app sends only the amount, the payer's name, the UPI reference if there is one, and the notification text. It reads no other app's notifications. Every payment and its result is listed on the app's screen.

## How a payment is matched

1. At checkout the website saves the order as "Awaiting payment" with its own amount: the total plus 1 to 99 paise, for example ₹1,003.37.
2. The customer pays that exact amount by UPI to the shop's Paytm UPI ID.
3. Paytm shows a notification on this phone. The app reads the amount and sends it to the order script with the secret key.
4. The script finds the one waiting order with that amount, sets it to Paid, and emails the owner and the customer.
5. The checkout page, which checks every 2.5 seconds, shows "Payment successful".

If nothing matches (a different amount, or the phone was off), the order stays waiting and the customer can enter their 12-digit UPI reference instead.

## Setting up

### 1. Update the order script

1. Open the "Extrudo Customers and Orders" sheet, then Extensions › Apps Script.
2. Replace `Code.gs` with `apps-script/Code.gs` from the extrudo repository and save.
3. Choose `setUpPaymentApp` in the function list and click Run. Copy the key from the Execution log.
4. Deploy › Manage deployments › pencil icon › Version: New version › Deploy. The web app URL stays the same.

### 2. Install the app on the phone

1. Copy `extrudo-pay.apk` to the phone and open it. Allow installing from that source when asked. Play Protect may warn that the app is unknown; choose to install anyway.
2. Open Extrudo Pay. Enter the web app URL (it ends in `/exec`) and the key, then tap **Save and test connection**. It should say "Connected".
3. **Notification access.** Android 13 and later block this for apps not from the Play Store until you allow it: tap **Open App info**, tap ⋮ at the top right, choose **Allow restricted settings**, and confirm. Then tap **Open notification access** and switch on Extrudo Pay.
4. **Keep it running.** Tap **Turn off battery limits** and allow. On Samsung, also go to Settings › Battery › Background usage limits › Never sleeping apps and add Extrudo Pay.
5. Optional: tick **Also read UPI credit SMS from my bank** as a backup. This needs the same "Allow restricted settings" step.

### 3. Test with a real order

Place a small order on the website and pay it. Within about 10 seconds the app's Recent activity should show "order EX… marked Paid ✓", and the checkout page should show "Payment successful". If the payment shows under **Paytm messages not understood**, copy that text so the reader in `PaymentParser.kt` can be updated.

## Building

Needs JDK 17 or later and the Android SDK (platform 35).

```bash
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew testDebugUnitTest assembleRelease
```

A release build is signed only when `keystore.properties` exists in the project folder (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). It is never committed. Without it, `./gradlew assembleDebug` gives an installable debug build. An update installs over the old app only if it is signed with the same key; otherwise uninstall the old one first and redo notification access.

## Files

- `PaymentParser.kt`: reads amount, payer and UPI reference from a message, and ignores payments you made, offers, cashback and requests.
- `PaymentListenerService.kt`: receives Paytm and Paytm for Business notifications.
- `SmsReceiver.kt`: reads bank SMS when switched on.
- `Reporter.kt`: sends payments to the script, keeps unsent ones in a queue that survives restarts, and retries with backoff.
- `MainActivity.kt`: the setup and activity screen.
