package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlatformPresentationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun allReportChoicesWrapAt320dpAndSelectOriginalValues() {
        var selected by mutableStateOf("service")
        compose.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f), LocalLayoutDirection provides LayoutDirection.Rtl) {
                    ReportKindSelector(selected) { selected = it }
                }
            }
        }
        listOf("عرض" to "service", "ريل" to "reel", "حساب" to "user", "رسالة" to "message").forEach { (label, kind) ->
            compose.onNodeWithText(label).assertIsDisplayed().performClick().assertIsSelected()
            compose.runOnIdle { assertEquals(kind, selected) }
        }
    }

    @Test fun loadingAndErrorDoNotDisplayFalseEmptyHistory() {
        var loading by mutableStateOf(true)
        var error by mutableStateOf("")
        var retries = 0
        compose.setContent {
            MyApplicationTheme {
                PlatformListStatus(loading, error, true, "لا توجد عمليات مسجّلة.") { retries++ }
            }
        }
        compose.onNodeWithText("جارٍ التحميل…").assertExists()
        compose.onNodeWithText("لا توجد عمليات مسجّلة.").assertDoesNotExist()
        compose.runOnIdle { loading = false; error = "تعذّر تحميل السجل" }
        compose.onNodeWithText("إعادة المحاولة").assertIsDisplayed().performClick()
        compose.onNodeWithText("لا توجد عمليات مسجّلة.").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1, retries); error = "" }
        compose.onNodeWithText("لا توجد عمليات مسجّلة.").assertIsDisplayed()
        assertEquals("حالة غير معروفة · حدّث السجل", operationLabel("unrecognized"))
        assertEquals("بانتظار تحقق مزود التحويل", operationLabel("provider_review"))
        assertEquals("تم السحب", operationLabel("paid"))
    }

    @Test fun longBlockedNameDoesNotHideActionAndReceiptCanScroll() {
        var unblocked = 0
        var showReceipt by mutableStateOf(false)
        val longName = "اسم مستخدم طويل باللغة العربية ".repeat(5).trim()
        val notice = "ملاحظات الإيصال الطويلة ".repeat(50).trim()
        val receipt = JSONObject()
            .put("account_name", longName)
            .put("amount_cents", 125)
            .put("status", "pending")
            .put("id", "operation_" + "0".repeat(100))
            .put("reference", "reference_" + "A".repeat(100))
            .put("receipt_notice", notice)
        compose.setContent {
            MyApplicationTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f, 1.6f), LocalLayoutDirection provides LayoutDirection.Rtl) {
                    Column {
                        BlockedAccountRow(longName, true) { unblocked++; showReceipt = true }
                        if (showReceipt) ReceiptDetailsDialog(receipt) { showReceipt = false }
                    }
                }
            }
        }
        compose.onNodeWithText(longName).assertIsDisplayed()
        compose.onNodeWithText("إلغاء الحظر").assertIsDisplayed().performClick()
        compose.onNodeWithText("إيصال العملية").assertIsDisplayed()
        compose.onNodeWithText("مرجع العملية").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("إغلاق").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, unblocked); assertFalse(showReceipt) }
    }
}
