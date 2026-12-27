package com.lagradost.cloudstream3.utils

import android.content.Context
import androidx.preference.PreferenceManager
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.ui.settings.extensions.RepositoryData
import com.lagradost.cloudstream3.utils.DataStore.getKey
import com.lagradost.cloudstream3.utils.DataStore.setKey

/** ChipzStream first-run seeding: profiles, repositories, TV-friendly defaults. */
object ChipzSeed {
    private const val SEEDED_KEY = "chipz_seeded_v1"
    const val YTTA = "YTTA"

    fun seed(context: Context) {
        try {
            if (context.getKey<Boolean>(SEEDED_KEY) == true) return
            DataStoreHelper.accounts = arrayOf(
                DataStoreHelper.Account(keyIndex = 0, name = "Keluarga", defaultImageIndex = 0),
                DataStoreHelper.Account(keyIndex = 1, name = "Livestreaming", defaultImageIndex = 1),
                DataStoreHelper.Account(keyIndex = 2, name = YTTA, defaultImageIndex = 2),
            )
            DataStoreHelper.selectedKeyIndex = 0
            context.setKey(
                "PREBUILT_REPOSITORIES",
                arrayOf(
                    RepositoryData("zvlzPlay", "https://cloudstream.zvlz.my.id/builds/repo.json"),
                    RepositoryData("IndoStream", "https://raw.githubusercontent.com/TeKuma25/IndoStream/builds/repo.json"),
                    RepositoryData("CXXX", "https://raw.githubusercontent.com/phisher98/CXXX/builds/CXXX.json"),
                )
            )
            val prefs = PreferenceManager.getDefaultSharedPreferences(context)
            prefs.edit()
                .putBoolean("auto_download_plugins_key2", false)
                .putBoolean("enable_nsfw_on_providers_key", false)
                .putStringSet("prefer_media_type_key_2", familyMediaTypes())
                .apply()
            context.setKey(SEEDED_KEY, true)
        } catch (_: Throwable) {
        }
    }

    private fun familyMediaTypes(): MutableSet<String> =
        TvType.entries.filter {
            it !in setOf(TvType.NSFW, TvType.Torrent, TvType.AudioBook, TvType.Podcast, TvType.Music, TvType.Audio)
        }.map { it.ordinal.toString() }.toMutableSet()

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
