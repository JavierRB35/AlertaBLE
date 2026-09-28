package com.julian.panicbutton.setup

import android.content.Context
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import com.julian.panicbutton.data.SettingsStore
import org.json.JSONObject

object SimSelection {
    fun pinDefaults(c: Context) {
        val s=SettingsStore(c)
        if(s.smsSim<0) {
            val id=SubscriptionManager.getDefaultSmsSubscriptionId()
            if(SubscriptionManager.isValidSubscriptionId(id) && id!=SubscriptionManager.DEFAULT_SUBSCRIPTION_ID) s.smsSim=id
        }
        if(s.callSim.isEmpty()) runCatching { call(c)?.let { s.callSim=key(it) } }
    }
    fun sms(c:Context):Int {
        val selected=SettingsStore(c).smsSim
        return if(selected>=0) selected else SubscriptionManager.getDefaultSmsSubscriptionId()
    }
    fun key(handle:PhoneAccountHandle)=JSONObject().put("component",handle.componentName.flattenToString()).put("id",handle.id).toString()
    @android.annotation.SuppressLint("MissingPermission")
    fun call(c:Context,selectedKey:String?=null):PhoneAccountHandle? {
        val manager=c.getSystemService(TelecomManager::class.java) ?: return null
        val wanted=selectedKey ?: SettingsStore(c).callSim
        return if(wanted.isEmpty()) manager.getDefaultOutgoingPhoneAccount("tel")
            else manager.callCapablePhoneAccounts.firstOrNull { key(it)==wanted }
    }
}
