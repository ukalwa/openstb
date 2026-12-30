package com.stalkerott.firetv.model

data class PlayTarget(
    val itemType: String, // "live" | "movie" | "episode"
    val externalId: String,
    val cmd: String? = null,
    val episodeNum: Int? = null,
    val title: String = "",
    val poster: String = "",
    val categoryExternalId: String? = null,
)
