package com.example

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.ResolveInfo
import androidx.test.core.app.ApplicationProvider
import com.example.service.ManualReplyHelper
import com.example.service.MessageFilterEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NewChatHelperTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    @Suppress("DEPRECATION")
    private fun installFakeLauncherApp(pkg: String) {
        val shadowPm = shadowOf(context.packageManager)
        val actInfo = ActivityInfo().apply {
            packageName = pkg
            name = "$pkg.Main"
            applicationInfo = ApplicationInfo().apply { packageName = pkg }
        }
        val pkgInfo = PackageInfo().apply {
            packageName = pkg
            applicationInfo = actInfo.applicationInfo
            activities = arrayOf(actInfo)
        }
        shadowPm.installPackage(pkgInfo)
        val launchIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            setPackage(pkg)
        }
        shadowPm.addResolveInfoForIntent(launchIntent, ResolveInfo().apply { activityInfo = actInfo })
    }

    @Test
    fun extractPhoneNumberForWhatsApp_normalizesIndonesianAndPreservesForeignCodes() {
        assertEquals("6281234567890", ManualReplyHelper.extractPhoneNumberForWhatsApp("0812-3456-7890"))
        assertEquals("6281234567890", ManualReplyHelper.extractPhoneNumberForWhatsApp("+62 812 3456 7890"))
        assertEquals("6281234567890", ManualReplyHelper.extractPhoneNumberForWhatsApp("6281234567890"))

        assertEquals("15551234567", ManualReplyHelper.extractPhoneNumberForWhatsApp("+1 (555) 123-4567"))
        assertEquals("60123456789", ManualReplyHelper.extractPhoneNumberForWhatsApp("+60 12 345 6789"))
        assertEquals("6591234567", ManualReplyHelper.extractPhoneNumberForWhatsApp("+65 9123 4567"))
        assertEquals("447911123456", ManualReplyHelper.extractPhoneNumberForWhatsApp("00447911123456"))

        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp(""))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("12345"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("01234567"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("0215551234"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("+08123456789"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("0000000000"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("12+34567890"))
        assertNull(ManualReplyHelper.extractPhoneNumberForWhatsApp("Budi 08123456789"))
    }

    @Test
    fun findPlaceholders_detectsBracketTokensAndIgnoresEmpty() {
        val text = "Halo [nama], total belanja [harga] untuk [nama]. Terima kasih []!"
        assertEquals(listOf("[nama]", "[harga]"), ManualReplyHelper.findPlaceholders(text))
        assertTrue(ManualReplyHelper.findPlaceholders("Halo Kak, siap kirim.").isEmpty())
    }

    @Test
    fun installedPackagesAndStrictBuildWhatsAppOpenIntent_respectSelection() {
        assertTrue(ManualReplyHelper.getInstalledWhatsAppPackages(context.packageManager).isEmpty())

        installFakeLauncherApp(MessageFilterEngine.PKG_WHATSAPP_BUSINESS)
        assertEquals(
            listOf(MessageFilterEngine.PKG_WHATSAPP_BUSINESS),
            ManualReplyHelper.getInstalledWhatsAppPackages(context.packageManager)
        )

        val businessIntent = ManualReplyHelper.buildWhatsAppOpenIntent(
            packageName = MessageFilterEngine.PKG_WHATSAPP_BUSINESS,
            phoneNumber = "0812-3456-7890",
            packageManager = context.packageManager,
            prefillText = "Halo Kak & selamat pagi",
            strictPackage = true
        )
        assertNotNull(businessIntent)
        assertEquals(MessageFilterEngine.PKG_WHATSAPP_BUSINESS, businessIntent?.`package`)
        assertEquals("https://wa.me/6281234567890", businessIntent?.data?.toString()?.substringBefore("?"))
        assertEquals("Halo Kak & selamat pagi", businessIntent?.data?.getQueryParameter("text"))

        val missingPersonal = ManualReplyHelper.buildWhatsAppOpenIntent(
            packageName = MessageFilterEngine.PKG_WHATSAPP,
            phoneNumber = "0812-3456-7890",
            packageManager = context.packageManager,
            prefillText = "Halo",
            strictPackage = true
        )
        assertNull(missingPersonal)
    }
}
