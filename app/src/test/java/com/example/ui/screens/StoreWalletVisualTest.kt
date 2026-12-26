package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.example.data.api.LayaliApi
import com.example.data.api.SessionStore
import com.example.notifications.NotificationRoutes
import com.example.ui.theme.MyApplicationTheme
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

/** Actual native store and wallet entry points with synthetic data only.
 * No real account, transaction, receipt, provider, advertisement or secret. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],qualifiers="ar-rSA-w320dp-h760dp-port-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StoreWalletVisualTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val origin="https://fixture.invalid"
    private val financialWrites=CopyOnWriteArrayList<String>()
    private fun list(vararg rows:JSONObject)=JSONObject().put("items",JSONArray(rows.toList()))
    private fun fixtureApi():LayaliApi {
        val session=object:SessionStore{
            override fun read()="synthetic-store-visual-session"
            override fun write(token:String)=Unit
            override fun clear()=Unit
        }
        val profile=JSONObject().put("id",71).put("public_id","12345").put("display_name","حساب تجريبي")
            .put("publishing_allowed",true).put("level",1)
        val packages=JSONArray().apply{
            listOf(100 to 0,500 to 0,1000 to 0,2500 to 100,5000 to 300,10000 to 800).forEach{ (coins,bonus)->
                put(JSONObject().put("coins",coins).put("bonus_points",bonus))
            }
        }
        return LayaliApi(origin,session,fixtureRequest={path,method,_->
            if(method!="GET" && (path.startsWith("/api/topup")||path.startsWith("/api/withdrawals")||
                    path.startsWith("/api/stripe")||path.startsWith("/api/nowpayments")||path.startsWith("/api/ads"))){
                financialWrites.add(path)
                error("Visual review must not submit a financial/provider/advertising action")
            }
            when {
                path=="/api/me"->profile
                path=="/api/payment-info"->JSONObject().put("packages",packages)
                    .put("banktr_enabled",true).put("shamcash_enabled",true)
                    .put("syriatel_cash_enabled",false).put("currency","USDT").put("network","BNB BEP20")
                    .put("address","0x"+"a".repeat(40))
                path=="/api/wallet"->JSONObject().put("available_cents",3200).put("reserved_cents",500)
                    .put("promotional_points",120).put("withdrawable_coins",800)
                path=="/api/topups"->list(JSONObject().put("id","synthetic-order").put("amount_cents",500)
                    .put("status","review_required").put("review_required",true))
                path=="/api/withdrawals"->list(JSONObject().put("id","synthetic-req").put("amount_cents",250)
                    .put("status","processing").put("network","usdttrc20"))
                path=="/api/financial-history"->list()
                else->list()
            }
        })
    }
    private fun snapshot(name:String){
        compose.waitForIdle()
        compose.runOnIdle {
            val view=compose.activity.findViewById<View>(android.R.id.content)
            val bmp=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
            view.draw(Canvas(bmp))
            File("build/reference-previews/$name.png").apply{parentFile?.mkdirs()}.outputStream().use{
                bmp.compress(Bitmap.CompressFormat.PNG,100,it)
            }
            bmp.recycle()
        }
    }
    private fun store(name:String,dark:Boolean=false){
        val api=fixtureApi()
        compose.setContent { MyApplicationTheme(darkTheme=dark) { CoinShopScreen(api,{}) } }
        compose.waitUntil(10000){compose.onAllNodesWithTag("pack_100").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("متجر الكوينز").assertIsDisplayed()
        compose.onNodeWithTag("pack_100").assertIsDisplayed()
        compose.onNodeWithTag("pack_500").assertIsDisplayed()
        snapshot("store-native-$name")
        compose.onNodeWithTag("pack_100").performClick()
        compose.waitUntil(10000){compose.onAllNodesWithText("اختر وسيلة الدفع").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("اختر وسيلة الدفع").assertIsDisplayed()
        compose.onNodeWithText("حوالة بنكية").assertIsDisplayed()
        snapshot("store-methods-native-$name")
        assertTrue(financialWrites.isEmpty())
    }
    @Test fun store320()=store("320")
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun store360()=store("360")
    @Test @Config(qualifiers="ar-rSA-w430dp-h900dp-port-mdpi") fun store430()=store("430")
    @Test @Config(qualifiers="ar-rSA-w360dp-h800dp-port-mdpi") fun storeDark360()=store("dark-360",true)
    @Test fun walletLargeFontUsesStackWithoutClipping(){
        compose.setContent {
            MyApplicationTheme {
                val base=LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(base.density,1.6f)){
                    RoyalWalletBalanceCard(3200,reserved=500,promotional=120)
                }
            }
        }
        val held=compose.onNodeWithText("المبلغ المحجوز").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val promo=compose.onNodeWithText("نقاط ترويجية").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue(promo.top>held.bottom)
        compose.onNodeWithText("غير قابلة للسحب",substring=false).assertIsDisplayed()
        snapshot("wallet-native-large-font-320")
    }
    @Test fun wallet320(){
        // Use the actual authenticated notification-to-wallet navigation route,
        // not a mock layout. No real app session is read or written.
        NotificationRoutes.pending.value=mapOf("category" to "wallet","account_id" to "71")
        val api=fixtureApi()
        try{
            compose.setContent{ ServerAppScreenContent(origin,testApi=api) }
            compose.waitUntil(10000){compose.onAllNodesWithText("سحب الأرباح").fetchSemanticsNodes().isNotEmpty()}
            compose.onNodeWithText("الرصيد المتاح").assertIsDisplayed()
            compose.onNodeWithText("سحب الأرباح").assertIsDisplayed()
            val held=compose.onNodeWithText("المبلغ المحجوز").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            val promo=compose.onNodeWithText("نقاط ترويجية").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(held.top,promo.top,1f)
            compose.onNodeWithText("غير قابلة للسحب",substring=false).assertIsDisplayed()
            snapshot("wallet-native-320")
            assertTrue(financialWrites.isEmpty())
        }finally{NotificationRoutes.pending.value=null}
    }
}
