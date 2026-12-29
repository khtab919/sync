package com.example.ui.screens

import android.app.Activity
import android.app.Application
import android.content.SharedPreferences
import com.inmobi.cmp.ChoiceCmp
import com.inmobi.cmp.ChoiceCmpCallback
import com.inmobi.cmp.core.model.ACData
import com.inmobi.cmp.core.model.GDPRData
import com.inmobi.cmp.core.model.gbc.GoogleBasicConsents
import com.inmobi.cmp.core.model.mspa.USRegulationData
import com.inmobi.cmp.model.ActionButton
import com.inmobi.cmp.model.ChoiceError
import com.inmobi.cmp.model.DisplayInfo
import com.inmobi.cmp.model.NonIABData
import com.inmobi.cmp.model.PingReturn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

private const val EXO_TCF_VENDOR = 997
private const val CMP_PUBLIC_PCODE = "CgAafSwFtXvHe"
private const val CMP_PRODUCTION_PACKAGE = "com.aistudio.layalilounge.x9m4kp"
// ExoClick's native & VAST transport of consent signals must be separately verified.
// This review intentionally cannot emit an ad request.
internal const val EXO_CMP_TRANSPORT_VERIFIED = false

internal data class ExoCmpSnapshot(val ready: Boolean = false, val tcStringPresent: Boolean = false,
    val eligible: Boolean = false, val showing: Boolean = false)

internal fun exoCmpAllowsPersonalized(
    ready:Boolean, showing:Boolean, gdprApplies:Int, tcString:String,
    disclosed:String, vendors:String, purposes:String
):Boolean {
    // Strict fail-closed gate: no fabrication, substitution, or inference from old terms.
    if (!ready || showing || gdprApplies != 1) return false
    if (tcString.length !in 10..16000 || !tcString.matches(Regex("[A-Za-z0-9_-]+(?:\\.[A-Za-z0-9_-]+)+"))) return false
    if (disclosed.getOrNull(EXO_TCF_VENDOR-1)!='1' || vendors.getOrNull(EXO_TCF_VENDOR-1)!='1') return false
    return listOf(1,3,4,7,10).all{purposes.getOrNull(it-1)=='1'}
}

/** Never sends the TC string to Relaxia, logs it, fabricates it, or reads it until
 * the signed-in adult account elects to review advertising privacy. */
internal object ExoCmpConsent : ChoiceCmpCallback {
    private val mutable=MutableStateFlow(ExoCmpSnapshot())
    val state=mutable.asStateFlow()
    private var prefs:SharedPreferences?=null
    private var started=false
    private var ready=false
    private var showing=false
    private val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
        if (key?.startsWith("IABTCF_")==true) refresh()
    }

    @Synchronized fun open(activity: Activity) {
        if(activity.packageName != CMP_PRODUCTION_PACKAGE) return
        if(!started) {
            try {
                val app=activity.application
                prefs=app.getSharedPreferences(app.packageName+"_preferences",0)
                prefs?.registerOnSharedPreferenceChangeListener(listener)
                started=true; ready=false; showing=true; refresh()
                ChoiceCmp.startChoice(app=app, packageId=CMP_PRODUCTION_PACKAGE, pCode=CMP_PUBLIC_PCODE, callback=this)
            }catch(_:Exception){started=false;ready=false;showing=false;refresh()}
        } else {
            showing=true;refresh()
            runCatching{ ChoiceCmp.forceDisplayUI(activity) }.onFailure{ready=false;showing=false;refresh()}
        }
    }

    @Synchronized private fun refresh() {
        val p=prefs
        val tc=runCatching{p?.getString("IABTCF_TCString","").orEmpty()}.getOrDefault("")
        val eligible=runCatching{
            exoCmpAllowsPersonalized(ready,showing,p?.getInt("IABTCF_gdprApplies",-1)?:-1,tc,
                p?.getString("IABTCF_DisclosedVendors","").orEmpty(),
                p?.getString("IABTCF_VendorConsents","").orEmpty(),
                p?.getString("IABTCF_PurposeConsents","").orEmpty())
        }.getOrDefault(false)
        mutable.value=ExoCmpSnapshot(ready,tc.isNotEmpty(),eligible,showing)
    }

    // Read the actual vendor consent only at the point of preparing an eligible ad.
    // Never retain or expose the string to the application backend.
    @Synchronized internal fun currentConsentForExoClick(): String? {
        refresh()
        if (!mutable.value.eligible || showing) return null
        return runCatching { prefs?.getString("IABTCF_TCString", null) }.getOrNull()
    }

    override fun onCmpLoaded(info: PingReturn) { ready=info.cmpLoaded; showing=info.displayStatus?.name!="HIDDEN"; refresh() }
    override fun onCMPUIStatusChanged(status: DisplayInfo) { showing=status.displayStatus?.name!="HIDDEN"; refresh() }
    override fun onIABVendorConsentGiven(gdprData: GDPRData) { refresh() }
    override fun onNonIABVendorConsentGiven(nonIABData: NonIABData) { refresh() }
    override fun onGoogleVendorConsentGiven(acData: ACData) { refresh() }
    override fun onCCPAConsentGiven(consentString: String) { ready=false;refresh() }
    override fun onGoogleBasicConsentChange(consents: GoogleBasicConsents) { refresh() }
    override fun onReceiveUSRegulationsConsent(usRegulationData: USRegulationData) { ready=false;refresh() }
    override fun onUserMovedToOtherState() { ready=false;refresh() }
    override fun onActionButtonClicked(actionButton: ActionButton) { refresh() }
    override fun onCmpError(error: ChoiceError) { ready=false;showing=false;refresh() }
}
