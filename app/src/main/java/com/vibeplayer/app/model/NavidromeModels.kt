package com.vibeplayer.app.model

/** Primary sidebar/tab sections and drill-down views for Navidrome. */
enum class NavidromeSection(val key: String) {
    NEWEST("newest"),
    FREQUENT("frequent"),
    ALBUMS("albums"),
    ARTISTS("artists"),
    FAVORITES("favorites"),
    PLAYLISTS("playlists"),
    SEARCH("search"),
    ALBUM("album"),
    ARTIST("artist"),
    PLAYLIST("playlist");

    val isPrimaryNav: Boolean
        get() = this == NEWEST || this == FREQUENT || this == ALBUMS ||
            this == ARTISTS || this == FAVORITES || this == PLAYLISTS

    companion object {
        val primarySections: List<NavidromeSection> = listOf(
            NEWEST, FREQUENT, ALBUMS, ARTISTS, FAVORITES, PLAYLISTS
        )
    }
}

enum class NavidromeItemKind(val key: String) {
    ALBUM("album"),
    ARTIST("artist"),
    PLAYLIST("playlist"),
    SONG("song");

    companion object {
        fun fromKey(key: String): NavidromeItemKind = entries.firstOrNull { it.key == key } ?: ALBUM
    }
}

data class NavidromeItem(
    val id: String,
    val kind: NavidromeItemKind,
    val name: String,
    val artist: String = "",
    val album: String = "",
    val coverId: String = "",
    val durationSec: Int = 0,
    val genre: String = "",
    val year: Int = 0,
    val count: Int = 0,
    val starred: Boolean = false
)

enum class NavidromePlaybackMode {
    SEQUENTIAL,
    SHUFFLE,
    REPEAT_ALL,
    REPEAT_ONE
}

enum class NavidromeLyricsState {
    IDLE,
    LOADING,
    TIMED,
    PLAIN,
    EMPTY,
    ERROR
}
