package com.julian.panicbutton.data

import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager

/** Runtime state is device encrypted. History stays credential encrypted. */
object RuntimeStorage {
    fun unlocked(context: Context): Boolean =
        context.getSystemService(UserManager::class.java)?.isUserUnlocked == true

    @Synchronized
    fun preferences(context: Context, name: String): SharedPreferences {
        val device = context.createDeviceProtectedStorageContext()
        val target = device.getSharedPreferences("${name}_device_v4", Context.MODE_PRIVATE)
        if (!target.getBoolean("storage_migrated_v4", false) && unlocked(context)) {
            val old = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            migrate(old, target, if (name == "panic_settings") setOf("logs", "preview") else emptySet())
        }
        return target
    }

    internal fun migrate(old: SharedPreferences, target: SharedPreferences, excluded: Set<String>) {
        // Copy once, commit atomically, and never overwrite state already written during locked boot.
        val edit = target.edit()
        for ((key, value) in old.all) {
            if (key in excluded || target.contains(key)) continue
            when (value) {
                is String -> edit.putString(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Float -> edit.putFloat(key, value)
                is Set<*> -> edit.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        check(edit.putBoolean("storage_migrated_v4", true).commit()) { "No se pudo preparar la recuperación tras reinicio" }
    }
}
