package com.lagradost.cloudstream3.utils

import android.app.Activity
import android.widget.Toast
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.setKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** ChipzStream provider guard: weekly on-device health check with fallback. */
object ChipzHealth {
    private val curated = setOf(
        "Idlix", "Otakudesu", "Samehadaku", "Ngefilm", "Dubbindo", "IPTV", "IndoTV"
    )
    private const val WEEK_MS = 7L * 24L * 60L * 60L * 1000L

    fun check(activity: Activity) {
        val last = activity.getKey<Long>("chipz_health_last") ?: 0L
        if (System.currentTimeMillis() - last < WEEK_MS) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val disabled = mutableListOf<String>()
                for (api in APIHolder.apis.withLock { APIHolder.apis.toList() }) {
                    if (api.name !in curated || TvType.NSFW in api.supportedTypes) continue
                    val ok = try {
                        val result = withTimeoutOrNull(20_000) { api.search("the") }
                        !result.isNullOrEmpty()
                    } catch (_: Throwable) {
                        false
                    }
                    val failKey = "chipz_health_fail_${api.name}"
                    val fails = if (ok) 0 else (activity.getKey<Int>(failKey) ?: 0) + 1
                    activity.setKey(failKey, fails)
                    if (fails >= 3) disabled.add(api.name)
                }
                if (disabled.isNotEmpty()) {
                    val toDisable = APIHolder.apis.withLock {
                        APIHolder.apis.filter {
                            it.name in disabled && TvType.NSFW !in it.supportedTypes
                        }
                    }
                    if (toDisable.isNotEmpty()) {
                        toDisable.forEach { APIHolder.removePluginMapping(it) }
                        MainActivity.afterPluginsLoadedEvent.invoke(false)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(
                                activity,
                                "Provider bermasalah dimatikan sementara: ${toDisable.joinToString { it.name }}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
                activity.setKey("chipz_health_last", System.currentTimeMillis())
            } catch (_: Throwable) {
            }
        }
    }
}
