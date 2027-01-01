package eu.kanade.tachiyomi.data.islam

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A chapter of Hisn al-Muslim. */
@Serializable
data class AzkarChapter(
    val id: String,
    @SerialName("ar") val arabic: String,
    @SerialName("en") val english: String,
    @SerialName("i") val items: List<Zikr>,
)

@Serializable
data class Zikr(
    @SerialName("t") val text: String,
    @SerialName("c") val count: Int,
    @SerialName("f") val virtue: String = "",
    @SerialName("s") val source: String = "",
)

data class DivineName(val arabic: String, val latin: String, val meaning: String)
