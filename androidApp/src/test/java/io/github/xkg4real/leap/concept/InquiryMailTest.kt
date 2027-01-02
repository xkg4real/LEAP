package io.github.xkg4real.leap.concept

import android.app.Application
import android.content.Intent
import android.net.Uri
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], application = Application::class)
class InquiryMailTest {
    @Test fun onlyAPreviewedMatchCanAddAnAmountToTheComposeIntent() {
        val record = FollowUp("private-record", "watcha", BillingChannel.WEB, 10, 15, false)
        assertNull(inquiryMailIntent(record, null))
        val charged = record.recordResult(Outcome.CHARGED, 16)
        assertNull(inquiryMailIntent(charged.copy(channel = BillingChannel.APPLE), null))
        assertNull(inquiryMailIntent(charged.copy(serviceId = "netflix"), null))
        val receipt = Payment("private-payment", "watcha", 12_900, 15, 1234, source = "private-source")
        val intent = requireNotNull(inquiryMailIntent(charged, receipt))
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        val raw = requireNotNull(intent.dataString)
        assertTrue(raw.startsWith("mailto:cs@watcha.com?subject="))
        assertTrue("12,900원" in Uri.decode(raw))
        assertFalse("private" in raw)
        assertFalse("12,900원" in Uri.decode(requireNotNull(inquiryMailIntent(charged, null)?.dataString)))
        assertEquals(Outcome.CHARGED, charged.outcome)
    }
}
