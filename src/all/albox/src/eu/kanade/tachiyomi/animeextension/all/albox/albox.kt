package eu.kanade.tachiyomi.animeextension.ar.albox

import androidx.preference.ListPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.animesource.ConfigurableAnimeSource
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.ParsedAnimeHttpSource
import eu.kanade.tachiyomi.network.GET
import extensions.utils.getPreferencesLazy
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject

class Albox : ConfigurableAnimeSource, ParsedAnimeHttpSource() {

    override val name = "Albox"
    override val baseUrl = "https://cinema.albox.co"
    override val lang = "ar"
    override val supportsLatest = true

    override val client: OkHttpClient = network.client

    private val preferences by lazy {
        getPreferencesLazy("albox_prefs")
    }

    private val PREF_QUALITY = "preferred_quality"
    private val PREF_EXTRACTORS = "preferred_extractors"

    // Default priority order
    private val defaultExtractorOrder =
        listOf("cloud01", "cloud02", "dood", "mp4upload", "okru", "vidbom", "voe")

    // ---------------------------
    // Requests
    // ---------------------------

    override fun popularAnimeRequest(page: Int): Request {
        val url = HttpUrl.parse("$baseUrl/api/v4/home")!!.newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        return GET(url.toString(), headers)
    }

    override fun latestUpdatesRequest(page: Int): Request {
        val url = HttpUrl.parse("$baseUrl/api/v4/home")!!.newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        return GET(url.toString(), headers)
    }

    override fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request {
        val urlBuilder = HttpUrl.parse("$baseUrl/api/v4/search")!!.newBuilder()
        urlBuilder.addQueryParameter("q", query)
        urlBuilder.addQueryParameter("page", page.toString())
        return GET(urlBuilder.build().toString(), headers)
    }

    override fun headersBuilder(): Headers.Builder = Headers.Builder().apply {
        add("User-Agent", "tachiyomi-extension")
        add("Accept", "application/json, text/plain, */*")
    }

    private val headers: Headers by lazy { headersBuilder().build() }

    // ---------------------------
    // Parsing
    // ---------------------------

    override fun popularAnimeParse(response: Response): AnimesPage {
        val body = response.body()?.string().orEmpty()
        val root = JSONObject(body)
        val sections = root.optJSONArray("sections") ?: JSONArray()
        val list = mutableListOf<SAnime>()

        for (i in 0 until sections.length()) {
            val section = sections.optJSONObject(i) ?: continue
            val sectionType = section.optString("section_type").orEmpty()
            if (sectionType.contains("poster", ignoreCase = true) ||
                section.optString("title").equals("Featured", ignoreCase = true)
            ) {
                val data = section.optJSONArray("data") ?: JSONArray()
                for (j in 0 until data.length()) {
                    val card = data.optJSONObject(j) ?: continue
                    val anime = SAnime.create()
                    val id = card.optLong("id", -1L)
                    anime.url = "/shows/$id"
                    anime.title = card.optString("title", "")
                    val style = card.optJSONObject("style")
                    anime.thumbnail_url = style?.optString("image") ?: style?.optString("logo")
                    list.add(anime)
                }
            }
        }
        return AnimesPage(list, false)
    }

    override fun latestUpdatesParse(response: Response): AnimesPage {
        // fallback: reuse popular parsing
        return popularAnimeParse(response)
    }

    override fun searchAnimeParse(response: Response): AnimesPage {
        val body = response.body()?.string().orEmpty()
        val root = JSONObject(body)
        val data = root.optJSONArray("data") ?: JSONArray()
        val list = mutableListOf<SAnime>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val anime = SAnime.create()
            val id = item.optLong("id", -1L)
            anime.url = "/shows/$id"
            anime.title = item.optString("title", "")
            val style = item.optJSONObject("style")
            anime.thumbnail_url = style?.optString("image") ?: item.optString("image")
            list.add(anime)
        }
        val meta = root.optJSONObject("meta")
        val currentPage = meta?.optInt("current_page", 1) ?: 1
        val lastPage = meta?.optInt("last_page", currentPage) ?: currentPage
        return AnimesPage(list, currentPage < lastPage)
    }

    override fun animeDetailsParse(response: Response): SAnime {
        val body = response.body()?.string().orEmpty()
        val root = JSONObject(body)
        val postInfo = root.optJSONObject("post_info") ?: JSONObject()
        return SAnime.create().apply {
            title = postInfo.optString("title", "")
            description = postInfo.optString("description", "")
            thumbnail_url = postInfo.optString("image", "")
            val id = postInfo.optLong("id", -1L)
            if (id > 0) url = "/shows/$id"
        }
    }

    override fun episodeListParse(response: Response): List<SEpisode> {
        val body = response.body()?.string().orEmpty()
        val root = JSONObject(body)
        val episodes = mutableListOf<SEpisode>()
        val eps = root.optJSONArray("episodes") ?: JSONArray()
        for (i in 0 until eps.length()) {
            val ep = eps.optJSONObject(i) ?: continue
            val sEp = SEpisode.create()
            val epId = ep.optLong("id", -1L)
            sEp.url = "/episodes/$epId"
            val epTitle = ep.optString("title", "Episode")
            sEp.name = epTitle
            sEp.episode_number = ep.optDouble("episode_number", -1.0).toFloat()
            episodes.add(sEp)
        }
        return episodes
    }

    override fun videoListParse(response: Response): List<Video> {
        val body = response.body()?.string().orEmpty()
        val root = JSONObject(body)
        val videos = mutableListOf<Video>()
        val vids = root.optJSONArray("videos") ?: JSONArray()
        for (i in 0 until vids.length()) {
            val v = vids.optJSONObject(i) ?: continue
            val url = v.optString("url", "")
            val quality = v.optString("quality", "Auto")
            if (url.isNotBlank()) {
                videos.add(Video(url, "${detectHost(url)} - $quality", url, null))
            }
        }
        return sortVideosByPreference(videos)
    }

    override fun videoListSelector() = throw UnsupportedOperationException("Not used.")
    override fun videoFromElement(element: org.jsoup.nodes.Element): Video = throw UnsupportedOperationException("Not used.")
    override fun episodeFromElement(element: org.jsoup.nodes.Element): SEpisode = throw UnsupportedOperationException("Not used.")
    override fun latestUpdatesSelector(): String = throw UnsupportedOperationException("Not used.")
    override fun latestUpdatesFromElement(element: org.jsoup.nodes.Element): SAnime = throw UnsupportedOperationException("Not used.")
    override fun popularAnimeSelector(): String = throw UnsupportedOperationException("Not used.")
    override fun popularAnimeFromElement(element: org.jsoup.nodes.Element): SAnime = throw UnsupportedOperationException("Not used.")
    override fun searchAnimeSelector(): String = throw UnsupportedOperationException("Not used.")
    override fun searchAnimeFromElement(element: org.jsoup.nodes.Element): SAnime = throw UnsupportedOperationException("Not used.")
    override fun animeDetailsSelector() = throw UnsupportedOperationException("Not used.")

    // ---------------------------
    // Helpers
    // ---------------------------

    private fun detectHost(url: String): String {
        val lower = url.lowercase()
        return when {
            "cloud01.albox.co" in lower -> "Cloud01"
            "cloud02.albox.co" in lower -> "Cloud02"
            "dood" in lower -> "Dood"
            "mp4upload" in lower -> "MP4Upload"
            "ok.ru" in lower -> "Okru"
            "vidbom" in lower -> "VidBom"
            "voe" in lower -> "Voe"
            else -> {
                try {
                    val u = HttpUrl.parse(url)
                    u?.host() ?: ""
                } catch (_: Exception) { "" }
            }
        }
    }

    private fun sortVideosByPreference(videos: List<Video>): List<Video> {
        val prefExtractors = preferences.getStringSet(PREF_EXTRACTORS, defaultExtractorOrder.toSet()) ?: defaultExtractorOrder.toSet()
        val extractorList = prefExtractors.toList()
        val preferredQuality = preferences.getString(PREF_QUALITY, "1080p") ?: "1080p"

        return videos.sortedWith(compareBy(
            { video ->
                val host = detectHost(video.url ?: "")
                val idx = extractorList.indexOfFirst { it.equals(host, ignoreCase = true) }
                if (idx >= 0) idx else extractorList.size + 10
            },
            { video ->
                val q = video.quality ?: ""
                if (q.contains(preferredQuality, true)) 0 else 1
            }
        ))
    }

    // ---------------------------
    // Preferences
    // ---------------------------

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val context = screen.context

        val qualityPref = ListPreference(context).apply {
            key = PREF_QUALITY
            title = "Preferred quality"
            entries = arrayOf("1080p", "720p", "480p", "360p", "Auto")
            entryValues = arrayOf("1080p", "720p", "480p", "360p", "Auto")
            setDefaultValue("1080p")
            summary = "%s"
        }

        val extractorPref = MultiSelectListPreference(context).apply {
            key = PREF_EXTRACTORS
            title = "Preferred servers"
            entries = arrayOf("Cloud01", "Cloud02", "Dood", "MP4Upload", "Okru", "VidBom", "Voe")
            entryValues = arrayOf("cloud01", "cloud02", "dood", "mp4upload", "okru", "vidbom", "voe")
            setDefaultValue(defaultExtractorOrder.toSet())
            summary = "Selected: %s"
        }

        screen.addPreference(qualityPref)
        screen.addPreference(extractorPref)
    }

    override fun getFilterList(): AnimeFilterList = AnimeFilterList()
}
