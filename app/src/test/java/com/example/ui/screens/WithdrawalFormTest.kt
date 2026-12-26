package com.example.ui.screens

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.ui.theme.MyApplicationTheme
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
class WithdrawalFormTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun authoritativeWalletCapabilitySupportsBroadcasterAndFailsClosed() {
        val wallet=org.json.JSONObject().put("withdrawal_eligible",true).put("withdrawable_coins",80)
        assertTrue(walletWithdrawalEligible(wallet,false))
        assertEquals(80L,walletWithdrawableCoins(wallet))
        wallet.put("withdrawal_eligible",false)
        assertFalse(walletWithdrawalEligible(wallet,true))
        wallet.put("withdrawal_eligible","true")
        assertFalse(walletWithdrawalEligible(wallet,true))
        wallet.remove("withdrawal_eligible")
        assertTrue(walletWithdrawalEligible(wallet,true))
        assertFalse(walletWithdrawalEligible(wallet,false))
        wallet.put("withdrawable_coins","80")
        assertNull(walletWithdrawableCoins(wallet))
        wallet.put("withdrawable_coins",-1)
        assertNull(walletWithdrawableCoins(wallet))
    }

    @Test fun amountAndNetworkValidationMatchExistingLimits() {
        assertEquals(1, withdrawalAmountCents("0.01"))
        assertEquals(125, withdrawalAmountCents("١٫٢٥"))
        assertEquals(1_000_000, withdrawalAmountCents("10000"))
        listOf("", "0", "-1", "10000.01", "0.001", "1e99").forEach {
            assertNull(withdrawalAmountCents(it))
        }
        val tron = "T" + "A".repeat(33)
        val bnb = "0x" + "a".repeat(40)
        assertTrue(withdrawalAddressValid("usdttrc20", tron))
        assertTrue(withdrawalAddressValid("usdtbsc", bnb))
        assertFalse(withdrawalAddressValid("usdttrc20", bnb))
        assertFalse(withdrawalAddressValid("legacy", tron))
        assertEquals("بانتظار تحقق مزود التحويل", withdrawalStatusLabel("provider_review"))
        assertEquals("حالة تحتاج تحديثًا", withdrawalStatusLabel("unknown"))
        assertEquals("1.25 USDT", withdrawalUsdt(125))
    }

    @Test fun narrowRtlFormConfirmsExactDraftWithoutCallingApi() {
        val requests = mutableListOf<WithdrawalDraft>()
        val original = "T" + "A".repeat(33)
        compose.setContent {
            var network by remember { mutableStateOf("usdttrc20") }
            var address by remember { mutableStateOf(original) }
            MyApplicationTheme {
                CompositionLocalProvider(
                    LocalDensity provides Density(1f, 1.6f),
                    LocalLayoutDirection provides LayoutDirection.Rtl
                ) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            WithdrawalForm(
                                withdrawable = 500, balanceReady = true, eligible = true,
                                amount = "1.25", onAmountChange = {}, network = network,
                                onNetworkChange = { network = it; address = "" },
                                address = address, onAddressChange = { address = it },
                                busy = false, retryBalance = {}, onSubmit = { requests += it }
                            )
                        }
                    }
                }
            }
        }
        compose.onNodeWithText("Tron · TRC20").performScrollTo().assertIsDisplayed().assertIsSelected()
        compose.onNodeWithText("BNB · BEP20").performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText("مراجعة طلب السحب").performScrollTo().assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText("Tron · TRC20").performScrollTo().performClick()
        compose.onNodeWithText("عنوان الاستلام").performScrollTo().performTextInput(original)
        compose.onNodeWithText("مراجعة طلب السحب").performScrollTo().assertIsEnabled().performClick()
        compose.onNodeWithText("تأكيد طلب السحب").assertIsDisplayed()
        // The editable field behind the modal and the review Text both have
        // the same value; query the actual confirmation dialog, not both roots.
        val inReview = hasAnyAncestor(isDialog())
        compose.onNode(hasText("1.25 USDT") and inReview).assertIsDisplayed()
        compose.onNode(hasText("Tron · TRC20") and inReview).assertIsDisplayed()
        compose.onNode(hasText(original) and inReview).performScrollTo().assertIsDisplayed()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        compose.onNodeWithText("تعديل").performClick()
        compose.runOnIdle { assertTrue(requests.isEmpty()) }
        compose.onNodeWithText("مراجعة طلب السحب").performScrollTo().performClick()
        compose.onNodeWithText("تأكيد وإرسال الطلب").performClick()
        compose.runOnIdle { assertEquals(listOf(WithdrawalDraft(125, "usdttrc20", original)), requests) }
    }

    @Test fun unavailableBalanceDoesNotInventEarningsOrEnableSubmission() {
        compose.setContent {
            MyApplicationTheme {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        WithdrawalForm(null, false, true, "1.00", {}, "usdttrc20", {},
                            "T" + "A".repeat(33), {}, false, {}, onSubmit = { fail("Unexpected submission") })
                    }
                }
            }
        }
        compose.onNodeWithText("غير متاح الآن").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("مراجعة طلب السحب").performScrollTo().assertIsNotEnabled()
    }
}
