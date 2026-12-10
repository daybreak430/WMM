package com.wmm.ledger

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import com.wmm.ledger.data.LedgerSnapshot
import com.wmm.ledger.data.Profile
import java.io.ByteArrayOutputStream
import org.junit.Rule
import org.junit.Test

class ProfileSettingsUiTest {
    @get:Rule val ui = createEmptyComposeRule()

    @Test fun avatarAndNicknameOpenTheirOwnActions() {
        val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.BLUE)
        val avatar = ByteArrayOutputStream().apply { bitmap.compress(Bitmap.CompressFormat.PNG, 100, this) }.toByteArray()
        bitmap.recycle()
        withLedger(LedgerSnapshot(profile = Profile(nickname = "晓", avatar = avatar))) { _, _ ->
            ui.waitUntil(10_000) { ui.onNodeWithContentDescription("个人设置").isDisplayed() }
            ui.onNodeWithContentDescription("个人设置").performTouchInput { click() }
            ui.onNodeWithText("更换头像", useUnmergedTree = true).performTouchInput { click() }
            ui.onNodeWithText("选择照片").assertIsDisplayed()
            ui.onNode(hasText("关闭") and hasAnyAncestor(isDialog())).performTouchInput { click() }
            ui.onNodeWithContentDescription("编辑昵称").performTouchInput { click() }
            ui.onNodeWithText("昵称").assertIsDisplayed()
        }
    }
}
