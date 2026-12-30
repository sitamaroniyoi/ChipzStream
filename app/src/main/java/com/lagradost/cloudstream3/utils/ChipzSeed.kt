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
            // Merge the repository list once; afterwards user deletions stick
            if (context.getKey<Boolean>("chipz_repos_v2") != true) {
                val existing = context.getKey<Array<RepositoryData>>("PREBUILT_REPOSITORIES")
                    ?: emptyArray()
                val merged = (existing.toList() + allRepositories.toList())
                    .distinctBy { it.url }
                context.setKey("PREBUILT_REPOSITORIES", merged.toTypedArray())
                context.setKey("chipz_repos_v2", true)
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

    private fun familyTvTypes(): List<TvType> =
        TvType.entries.filter {
            it !in setOf(
                TvType.NSFW, TvType.Live, TvType.Torrent,
                TvType.AudioBook, TvType.Podcast, TvType.Music, TvType.Audio
            )
        }

    private fun familyMediaTypes(): MutableSet<String> =
        familyTvTypes().map { it.ordinal.toString() }.toMutableSet()

    private val defaultPlugins = listOf(
        "https://cloudstream.zvlz.my.id/builds/repo.json" to
            listOf("Idlix", "Kuramanime", "IPTV"),
        "https://raw.githubusercontent.com/TeKuma25/IndoStream/builds/repo.json" to
            listOf("Dutamovie", "Anoboy", "Dubbindo", "IndoTV"),
    )

    /** Install the curated extension set once; retries on later launches if offline. */
    fun installDefaults(activity: Activity) {
        if (activity.getKey<Boolean>("chipz_plugins_v2") == true) return
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val installed = PluginManager.getPluginsOnline().map { it.internalName }.toSet()
                val seen = activity.getKey<Array<String>>("chipz_seen_providers")
                    ?.toMutableSet() ?: mutableSetOf()
                // Providers that were already defaults before v1.5.1: if the user
                // deleted one of those, respect it. New defaults (Dutamovie,
                // Kuramanime, Anoboy) install even if syncRemote marked them seen.
                val oldDefaults = setOf("Idlix", "IPTV", "Dubbindo", "IndoTV")
                var allDone = true
                var downloadedAny = false
                for ((repoUrl, names) in defaultPlugins) {
                    val wanted = names.filter {
                        it !in installed && !(it in seen && it in oldDefaults)
                    }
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
                        if (ok) {
                            downloadedAny = true
                            seen.add(name)
                        } else allDone = false
                    }
                }
                if (downloadedAny) {
                    activity.setKey("chipz_seen_providers", seen.toTypedArray())
                }
                if (allDone) activity.setKey("chipz_plugins_v2", true)
                val homeBefore = DataStoreHelper.currentHomePage
                if (homeBefore.isNullOrBlank() || homeBefore == "None") {
                    val currentAccountName = DataStoreHelper.accounts
                        .firstOrNull { it.keyIndex == DataStoreHelper.selectedKeyIndex }?.name
                        ?: "Keluarga"
                    applyProfile(activity, currentAccountName)
                }
                if (downloadedAny || DataStoreHelper.currentHomePage != homeBefore) {
                    com.lagradost.cloudstream3.MainActivity.afterPluginsLoadedEvent.invoke(false)
                }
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
                // Respect user deletions: only auto-install providers never seen before.
                // On first sync after this update, everything currently active counts as
                // seen, so providers the user already deleted stay deleted.
                val seen = activity.getKey<Array<String>>("chipz_seen_providers")?.toSet()
                if (seen == null) {
                    val activeNames = (0 until active.length())
                        .map { active.getJSONObject(it).optString("name") }
                    activity.setKey(
                        "chipz_seen_providers",
                        (installed + activeNames).toTypedArray()
                    )
                    return@launch
                }
                val newSeen = seen.toMutableSet()
                var downloadedAny = false
                val nsfwCategories = setOf("jav", "western", "hentai")
                for (i in 0 until active.length()) {
                    val item = active.getJSONObject(i)
                    val category = item.optString("category").lowercase()
                    if (category in nsfwCategories) continue
                    val name = item.optString("name")
                    val repoUrl = item.optString("repositoryUrl")
                    if (name.isEmpty() || repoUrl.isEmpty() || name in installed) continue
                    if (name in seen) continue // user deleted it, do not reinstall
                    val plugins = RepositoryManager.getRepoPlugins(
                        RepositoryData(repoUrl, repoUrl)
                    ) ?: continue
                    val plugin = plugins.firstOrNull { it.plugin.internalName == name }?.plugin
                        ?: continue
                    val ok = PluginManager.downloadPlugin(
                        activity, plugin.url, plugin.fileHash,
                        plugin.internalName, repoUrl, true
                    )
                    if (ok) {
                        newSeen.add(name)
                        downloadedAny = true
                    }
                }
                activity.setKey("chipz_seen_providers", newSeen.toTypedArray())
                if (downloadedAny) {
                    com.lagradost.cloudstream3.MainActivity.afterPluginsLoadedEvent.invoke(false)
                }
                val disabled = json.optJSONArray("disabled")
                if (disabled != null && disabled.length() > 0) {
                    val names = (0 until disabled.length()).map { disabled.optString(it) }.toSet()
                    val toDisable = com.lagradost.cloudstream3.APIHolder.apis.withLock {
                        com.lagradost.cloudstream3.APIHolder.apis.filter {
                            it.name in names && TvType.NSFW !in it.supportedTypes
                        }
                    }
                    toDisable.forEach {
                        com.lagradost.cloudstream3.APIHolder.removePluginMapping(it)
                    }
                    if (toDisable.isNotEmpty()) {
                        com.lagradost.cloudstream3.MainActivity.afterPluginsLoadedEvent.invoke(false)
                    }
                }
            } catch (_: Throwable) {
            }
        }
    }

    /** Profile separation: NSFW inside YTTA only, Live in Livestreaming, family types elsewhere. */
    fun applyProfile(context: Context?, accountName: String) {
        val ctx = context ?: return
        try {
            val prefs = PreferenceManager.getDefaultSharedPreferences(ctx)
            when {
                accountName == YTTA -> {
                    prefs.edit()
                        .putBoolean("enable_nsfw_on_providers_key", true)
                        .putStringSet("prefer_media_type_key_2", mutableSetOf(TvType.NSFW.ordinal.toString()))
                        .apply()
                    DataStoreHelper.homePreference = listOf(TvType.NSFW)
                    ensureDefaultHome(listOf("JavGuru", "JavSubId"), fallbackType = TvType.NSFW)
                }
                accountName.equals("Livestreaming", ignoreCase = true) -> {
                    prefs.edit()
                        .putBoolean("enable_nsfw_on_providers_key", false)
                        .putStringSet("prefer_media_type_key_2", mutableSetOf(TvType.Live.ordinal.toString()))
                        .apply()
                    DataStoreHelper.homePreference = listOf(TvType.Live)
                    ensureDefaultHome(
                        listOf("Indo IPTV", "IPTV Indonesia", "IndoTV", "IPTV"),
                        fallbackType = TvType.Live
                    )
                }
                else -> {
                    prefs.edit()
                        .putBoolean("enable_nsfw_on_providers_key", false)
                        .putStringSet("prefer_media_type_key_2", familyMediaTypes())
                        .apply()
                    DataStoreHelper.homePreference = familyTvTypes()
                    ensureDefaultHome(
                        listOf("Idlix", "Dutamovie", "LayarKaca"),
                        fallbackType = TvType.Movie
                    )
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun ensureDefaultHome(
        preferredOrder: List<String>,
        fallbackType: TvType? = null
    ) {
        val current = DataStoreHelper.currentHomePage
        if (!current.isNullOrBlank() && current != "None") return
        val apis = com.lagradost.cloudstream3.APIHolder.apis.withLock {
            com.lagradost.cloudstream3.APIHolder.apis.toList()
        }
        val preferredPick = preferredOrder.firstNotNullOfOrNull { target ->
            apis.firstOrNull { it.name.equals(target, ignoreCase = true) }?.name
        }
        val fallbackPick = if (preferredPick == null && fallbackType != null) {
            apis.firstOrNull {
                fallbackType in it.supportedTypes &&
                    (fallbackType == TvType.NSFW || TvType.NSFW !in it.supportedTypes)
            }?.name
        } else {
            null
        }
        val pick = preferredPick ?: fallbackPick ?: return
        DataStoreHelper.currentHomePage = pick
    }
}
