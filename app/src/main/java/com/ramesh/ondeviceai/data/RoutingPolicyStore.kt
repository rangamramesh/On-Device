package com.ramesh.ondeviceai.data

import android.content.Context
import androidx.core.content.edit
import com.ramesh.gemmarouter.router.RoutingPolicy

/** Remembers the chosen routing policy across launches. */
object RoutingPolicyStore {
    private const val PREFS = "routing"
    private const val KEY = "policy"

    fun load(context: Context): RoutingPolicy =
        parse(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null))

    fun save(context: Context, policy: RoutingPolicy) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString(KEY, policy.name) }
    }

    /** Unknown or missing values fall back to the default, so a renamed policy never crashes the app. */
    fun parse(value: String?): RoutingPolicy =
        RoutingPolicy.entries.firstOrNull { it.name == value } ?: RoutingPolicy.PREFER_ON_DEVICE
}
