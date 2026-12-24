package com.example

import android.graphics.BitmapFactory
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.crypto.E2eeEngine
import com.example.data.local.AppDatabase
import com.example.data.local.DraftEntity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = DigitalApplication::class)
class MainActivityStartupTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `main activity launches and renders auth screen without crashing`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_submit_button").performScrollTo().assertExists()
        composeTestRule.onNodeWithTag("auth_tab_register").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("register_name_input").performScrollTo().assertExists()
        composeTestRule.onNodeWithTag("auth_language_toggle").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_tab_login").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_forgot_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auth_send_reset_otp").performScrollTo().assertExists()
    }

    @Test
    fun `drawables and room database and e2ee work`() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<DigitalApplication>()
        assertNotNull(BitmapFactory.decodeResource(ctx.resources, R.drawable.img_welcome_hero))
        assertNotNull(BitmapFactory.decodeResource(ctx.resources, R.drawable.img_empty_chats))
        assertNotNull(BitmapFactory.decodeResource(ctx.resources, R.drawable.ic_digital_fg))

        val db = AppDatabase.get(ctx)
        db.localCacheDao().saveDraft(DraftEntity("test_conv", "hello"))
        val loaded = db.localCacheDao().getDraft("test_conv")
        assertTrue(loaded?.text == "hello")

        val pub = E2eeEngine.getLocalPublicKeyBase64()
        assertTrue(pub.isNotBlank())
    }
}
