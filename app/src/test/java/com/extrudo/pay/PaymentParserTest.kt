package com.extrudo.pay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The incoming wording below is typical of Paytm and bank alerts, not copied
 * from real messages. Add real examples here as they are seen.
 */
class PaymentParserTest {

    @Test fun paytmReceivedFrom() {
        val p = PaymentParser.parse("Received ₹1,003.37 from RAJAN NAGPAL")!!
        assertEquals(1003.37, p.amount, 0.001)
        assertEquals("RAJAN NAGPAL", p.payer)
    }

    @Test fun paytmAmountFirst() {
        val p = PaymentParser.parse("₹248.05 received from Test Buyer in your Paytm UPI")!!
        assertEquals(248.05, p.amount, 0.001)
        assertEquals("Test Buyer", p.payer)
    }

    @Test fun paytmTitleAndText() {
        val p = PaymentParser.parse("Payment Received · ₹731 received from Kunal Saini via UPI")!!
        assertEquals(731.0, p.amount, 0.001)
        assertEquals("Kunal Saini", p.payer)
    }

    @Test fun bankSmsWithRef() {
        val p = PaymentParser.parse("Received Rs.1003.37 in your Kotak Bank a/c XX6847 from nagpalrajan97@okhdfc on 28-11-26. UPI Ref:669824116580.")!!
        assertEquals(1003.37, p.amount, 0.001)
        assertEquals("669824116580", p.ref)
    }

    @Test fun bankSmsCredited() {
        val p = PaymentParser.parse("INR 1,250.10 credited to A/c XX1234 on 28-Nov-26 by VPA abc@ybl (UPI Ref No 512345678901).")!!
        assertEquals(1250.10, p.amount, 0.001)
        assertEquals("512345678901", p.ref)
    }

    // Real messages from the first live test, 2 Dec 2026.
    @Test fun realPaytmNotification() {
        val p = PaymentParser.parse("Received ₹543.26 from Kunal Saini · Deposited in your ICICI Bank - 1248 on 02 December at 10:40 PM")!!
        assertEquals(543.26, p.amount, 0.001)
        assertEquals("Kunal Saini", p.payer)
    }

    @Test fun realIciciSms() {
        val p = PaymentParser.parse("Dear Customer, Acct XX248 is credited with Rs 543.26 on 02-Dec-26 from KUNAL SAINI. UPI:221916094823-ICICI Bank.")!!
        assertEquals(543.26, p.amount, 0.001)
        assertEquals("KUNAL SAINI", p.payer)
        assertEquals("221916094823", p.ref)
    }

    @Test fun ignoresPaymentsYouMade() {
        assertNull(PaymentParser.parse("Paid ₹200 to Airtel"))
        assertNull(PaymentParser.parse("Rs.645.00 debited from A/c XX6847 for UPI payment"))
        assertNull(PaymentParser.parse("You paid ₹99 to Swiggy"))
    }

    @Test fun ignoresOffersAndRequests() {
        assertNull(PaymentParser.parse("You've received a cashback of ₹100!"))
        assertNull(PaymentParser.parse("Rahul has requested ₹500 from you"))
        assertNull(PaymentParser.parse("Payment of ₹500 failed. Money will be refunded"))
        assertNull(PaymentParser.parse("Your electricity bill of ₹1,280 is due"))
    }

    @Test fun ignoresTextWithoutAmount() {
        assertNull(PaymentParser.parse("Received a new message from Paytm"))
    }
}
