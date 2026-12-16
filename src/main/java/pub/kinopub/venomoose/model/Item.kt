package pub.kinopub.venomoose.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Core content entity. Translated from v5/c0.java (Item, 389 lines).
 * Every field is nullable — Gson was in lenient mode, all boxed types.
 */
@Serializable
data class Item(

    @SerialName("id")
    val id: Int? = 0,

    @SerialName("type")
    val type: String? = "",

    @SerialName("subtype")
    val subtype: String? = "",

    @SerialName("title")
    val title: String? = "",

    @SerialName("year")
    val year: Int? = 0,

    @SerialName("cast")
    val cast: String? = "",

    @SerialName("director")
    val director: String? = "",

    @SerialName("voice")
    val voice: String? = "",

    @SerialName("plot")
    val plot: String? = "",

    @SerialName("genres")
    val genres: List<Genre>? = emptyList(),

    @SerialName("countries")
    val countries: List<IdTitle>? = emptyList(),

    @SerialName("langs")
    val langs: Int? = 0,

    @SerialName("quality")
    val quality: String? = "",

    @SerialName("ac3")
    val ac3: Int? = 0,

    @SerialName("fps")
    val fps: Float? = -1f,

    @SerialName("age_rating")
    val ageRating: Int? = -1,

    @SerialName("duration")
    val duration: Duration? = Duration(),

    @SerialName("imdb")
    val imdb: Int? = 0,

    @SerialName("imdb_rating")
    val imdbRating: Double? = 0.0,

    @SerialName("imdb_votes")
    val imdbVotes: Int? = 0,

    @SerialName("kinopoisk")
    val kinopoisk: Int? = 0,

    @SerialName("kinopoisk_rating")
    val kinopoiskRating: Double? = 0.0,

    @SerialName("kinopoisk_votes")
    val kinopoiskVotes: Int? = 0,

    @SerialName("rating")
    val rating: Int? = 0,

    @SerialName("rating_votes")
    val ratingVotes: String? = "",

    @SerialName("rating_percentage")
    val ratingPercentage: String? = "",

    @SerialName("views")
    val views: Int? = 0,

    @SerialName("comments")
    val comments: Int? = 0,

    @SerialName("posters")
    val posters: Posters? = Posters(),

    @SerialName("trailer")
    val trailer: Trailer? = Trailer(),

    @SerialName("finished")
    val finished: Boolean? = false,

    @SerialName("advert")
    val advert: Boolean? = false,

    @SerialName("poor_quality")
    val poorQuality: Boolean? = false,

    @SerialName("subtitles")
    val subtitles: String? = "",

    @SerialName("bookmarks")
    val bookmarks: List<IdTitle>? = emptyList(),

    @SerialName("videos")
    val videos: List<Video>? = emptyList(),

    @SerialName("seasons")
    val seasons: List<Season>? = emptyList(),

    @SerialName("total")
    val total: Int? = 0,

    @SerialName("watched")
    val watched: Int? = 0,

    @SerialName("new")
    val newItem: Int? = 0,

    @SerialName("created_at")
    val createdAt: Int? = 0,

    @SerialName("updated_at")
    val updatedAt: Int? = 0,

    @SerialName("in_watchlist")
    val inWatchlist: Boolean? = false,

    @SerialName("subscribed")
    val subscribed: Boolean? = false
)
