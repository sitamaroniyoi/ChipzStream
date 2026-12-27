package com.lagradost.cloudstream3.utils

import android.app.Activity
import android.content.Context
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.plugins.RepositoryManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import com.lagradost.cloudstream3.ui.settings.extensions.RepositoryData
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.setKey

/** ChipzStream first-run seeding: profiles, repositories, TV-friendly defaults. */
object ChipzSeed {
    private const val SEEDED_KEY = "chipz_seeded_v1"
    const val YTTA = "YTTA"

    private val allRepositories = arrayOf(
        RepositoryData("zvlzPlay", "https://cloudstream.zvlz.my.id/builds/repo.json"),
        RepositoryData("IndoStream", "https://raw.githubusercontent.com/TeKuma25/IndoStream/builds/repo.json"),
        RepositoryData("CXXX", "https://raw.githubusercontent.com/phisher98/CXXX/builds/CXXX.json"),
        RepositoryData("ChipzProviders", "https://raw.githubusercontent.com/sitamaroniyoi/ChipzProviders/main/repo.json"),
        RepositoryData("Phisher Repo", "https://raw.githubusercontent.com/phisher98/cloudstream-extensions-phisher/builds/repo.json"),
    )

    fun seed(context: Context) {
        try {
            // Always merge the full repository list, also for existing installs
            val existing = context.getKey<Array<RepositoryData>>("PREBUILT_REPOSITORIES")
                ?: emptyArray()
            val merged = (existing.toList() + allRepositories.toList())
                .distinctBy { it.url }
            if (merged.size != existing.size) {
                context.setKey("PREBUILT_REPOSITORIES", merged.toTypedArray())
            }
            if (context.getKey<Boolean>(SEEDED_KEY) == true) return
            DataStoreHelper.accounts = arrayOf(
                DataStoreHelper.Account(keyIndex = 0, name = "Keluarga", defaultImageIndex = 0),
                DataStoreHelper.Account(keyIndex = 1, name = "Livestreaming", defaultImageIndex = 1),
                DataStoreHelper.Account(keyIndex = 2, name = YTTA, defaultImageIndex = 2),
            )
            DataStoreHelper.selectedKeyIndex = 0
            context.setKey("PREBUILT_REPOSITORIES", allRepositories)
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            prefs.edit()
                .putBoolean("auto_download_plugins_key2", false)
                .putBoolean("enable_nsfw_on_providers_key", false)
                .putStringSet("prefer_media_type_key_2", familyMediaTypes())
                .putBoolean("show_trailers_key", false)
                .putBoolean("preview_seekbar_key", false)
                .putBoolean("tv_layout_clock_key", true)
                .putBoolean("compressor_enabled_key", true)
                .apply()
            context.setKey(SEEDED_KEY, true)
        } catch (_: Throwable) {
        }
    }

    private fun familyMediaTypes(): MutableSet<String> =
        TvType.entries.filter {
            it !in setOf(TvType.NSFW, TvType.Torrent, TvType.AudioBook, TvType.Podcast, TvType.Music, TvType.Audio)
        }.map { it.ordinal.toString() }.toMutableSet()

    private val defaultPlugins = listOf(
        "https://cloudstream.zvlz.my.id/builds/repo.json" to
            listOf("Idlix", "Otakudesu", "Samehadaku", "IPTV"),
        "https://raw.githubusercontent.com/TeKuma25/IndoStream/builds/repo.json" to
            listOf("Ngefilm", "Dubbindo", "IndoTV", "Nekopoi"),
        "https://raw.githubusercontent.com/phisher98/CXXX/builds/CXXX.json" to
            listOf("MissAV", "SuperJav", "FullPorner", "Hanime"),
    )

    /** Install the curated extension set once; retries on later launches if offline. */
    fun installDefaults(activity: Activity) {
        if (activity.getKey<Boolean>("chipz_plugins_v1") == true) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val installed = PluginManager.getPluginsOnline().map { it.internalName }.toSet()
                var allDone = true
                for ((repoUrl, names) in defaultPlugins) {
                    val wanted = names.filter { it !in installed }
                    if (wanted.isEmpty()) continue
                    val plugins = RepositoryManager.getRepoPlugins(
                        RepositoryData(repoUrl, repoUrl)
                    ) ?: run { allDone = false; continue }
                    for (name in wanted) {
                        val plugin = plugins.firstOrNull { it.plugin.internalName == name }?.plugin
                        if (plugin == null) { allDone = false; continue }
                        val ok = PluginManager.downloadPlugin(
                            activity, plugin.url, plugin.fileHash,
                            plugin.internalName, repoUrl, true
                        )
                        if (!ok) allDone = false
                    }
                }
                if (allDone) activity.setKey("chipz_plugins_v1", true)
            } catch (_: Throwable) {
            }
        }
    }

    /** Sync active provider list from the ChipzStream repo (updated daily by workflow). */
    fun syncRemote(activity: Activity) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val text = java.net.URL(
                    "https://raw.githubusercontent.com/sitamaroniyoi/ChipzStream/master/chipz-providers.json"
                ).readText()
                val json = org.json.JSONObject(text)
                val active = json.optJSONArray("active") ?: return@launch
                val installed = PluginManager.getPluginsOnline().map { it.internalName }.toSet()
                for (i in 0 until active.length()) {
                    val item = active.getJSONObject(i)
                    val name = item.optString("name")
                    val repoUrl = item.optString("repositoryUrl")
                    if (name.isEmpty() || repoUrl.isEmpty() || name in installed) continue
                    val plugins = RepositoryManager.getRepoPlugins(
                        RepositoryData(repoUrl, repoUrl)
                    ) ?: continue
                    val plugin = plugins.firstOrNull { it.plugin.internalName == name }?.plugin
                        ?: continue
                    PluginManager.downloadPlugin(
                        activity, plugin.url, plugin.fileHash,
                        plugin.internalName, repoUrl, true
                    )
                }
                val disabled = json.optJSONArray("disabled")
                if (disabled != null && disabled.length() > 0) {
                    val names = (0 until disabled.length()).map { disabled.optString(it) }.toSet()
                    com.lagradost.cloudstream3.APIHolder.apis =
                        com.lagradost.cloudstream3.APIHolder.apis.filter { it.name !in names }
                    com.lagradost.cloudstream3.APIHolder.apiMap = null
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** NSFW follows the profile: on inside YTTA only, off everywhere else. */
    fun applyProfile(context: Context?, accountName: String) {
        val ctx = context ?: return
        try {
            val isYtta = accountName == YTTA
            val types = familyMediaTypes()
            if (isYtta) types.add(TvType.NSFW.ordinal.toString())
            PreferenceManager.getDefaultSharedPreferences(ctx).edit()
                .putBoolean("enable_nsfw_on_providers_key", isYtta)
                .putStringSet("prefer_media_type_key_2", types)
                .apply()
        } catch (_: Throwable) {
        }
    }
}
