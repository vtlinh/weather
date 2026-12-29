package vu.linh.weather

import org.json.JSONArray

/** A version of the app, with what it brought. [isNew] when the installed app is older. */
data class Release(
    val version: String,
    val notes: List<String>,
    val isNew: Boolean = false,
) {
    companion object {
        /**
         * What each version brought, newest first, from the lists in the [installed] app and in the newest one that is
         * [published], as far as this app has heard of it.
         */
        fun list(
            installed: String,
            published: String?,
        ): List<Release> {
            val upToThisApp = read(installed)
            val known = upToThisApp.map { it.version }.toSet()
            val upToNewest = read(published ?: "[]")
            // What was published last time this app looked can be older than the app itself.
            if (upToNewest.all { it.version in known }) return upToThisApp
            return upToNewest.map { it.copy(isNew = it.version !in known) }
        }

        private fun read(json: String): List<Release> {
            val releases = JSONArray(json)
            return List(releases.length()) {
                val release = releases.getJSONObject(it)
                val notes = release.getJSONArray("notes")
                Release(release.getString("version"), List(notes.length(), notes::getString))
            }
        }
    }
}
