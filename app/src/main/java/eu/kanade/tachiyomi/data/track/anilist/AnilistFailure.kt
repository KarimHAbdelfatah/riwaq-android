package eu.kanade.tachiyomi.data.track.anilist

import com.apollographql.apollo.api.ApolloResponse
import com.apollographql.apollo.api.Operation
import com.apollographql.apollo.exception.ApolloHttpException
import com.apollographql.apollo.exception.ApolloNetworkException
import dev.icerock.moko.resources.StringResource
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import tachiyomi.i18n.MR
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/** Why AniList could not be loaded, with [detail] being what the server or the phone reported. */
data class AnilistFailure(val kind: Kind, val detail: String?) {

    enum class Kind(val label: StringResource) {
        Disabled(MR.strings.riwaq_anilist_disabled),
        Blocked(MR.strings.riwaq_anilist_blocked),
        Login(MR.strings.riwaq_anilist_login_invalid),
        TooMany(MR.strings.riwaq_anilist_too_many),
        Down(MR.strings.riwaq_anilist_down),
        Offline(MR.strings.riwaq_anilist_offline),
        Other(MR.strings.riwaq_home_error),
    }

    companion object {
        private const val MAX_DETAIL = 200

        /** [message] is AniList's own error, which a page from the service in front of it doesn't have. */
        fun of(status: Int?, message: String?): AnilistFailure {
            val kind = when {
                message?.contains("temporarily disabled", ignoreCase = true) == true -> Kind.Disabled
                status == 401 || message?.contains("invalid token", ignoreCase = true) == true -> Kind.Login
                status == 403 && message == null -> Kind.Blocked
                status == 429 -> Kind.TooMany
                status != null && status >= 500 -> Kind.Down
                else -> Kind.Other
            }
            val detail = listOfNotNull(status?.let { "HTTP $it" }, message).joinToString(": ")
            return AnilistFailure(kind, detail.take(MAX_DETAIL).ifEmpty { null })
        }

        fun of(error: Throwable): AnilistFailure = when (error) {
            is AnilistException -> error.failure
            is UnknownHostException, is SocketTimeoutException, is SocketException, is SSLException ->
                AnilistFailure(Kind.Offline, describe(error))
            else -> AnilistFailure(Kind.Other, describe(error))
        }

        private fun describe(error: Throwable) =
            listOfNotNull(error::class.simpleName, error.message).joinToString(": ").take(MAX_DETAIL)

        /** The messages in a GraphQL error reply, or null if [body] isn't one. */
        fun parseMessage(body: String?): String? = try {
            val errors = (Json.parseToJsonElement(body.orEmpty()) as? JsonObject)?.get("errors") as? JsonArray
            errors.orEmpty()
                .mapNotNull { ((it as? JsonObject)?.get("message") as? JsonPrimitive)?.contentOrNull }
                .joinToString(" ")
                .ifBlank { null }
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}

class AnilistException(val failure: AnilistFailure) : Exception(failure.detail)

/** The data of a complete reply. Anything else throws, with the reason kept. */
internal fun <D : Operation.Data> ApolloResponse<D>.orThrow(): D {
    when (val e = exception) {
        null -> Unit
        is ApolloHttpException -> {
            val body = e.body?.use { it.readUtf8() }
            throw AnilistException(AnilistFailure.of(e.statusCode, AnilistFailure.parseMessage(body)))
        }
        is ApolloNetworkException -> throw e.cause ?: e
        else -> throw e
    }
    val problems = errors
    if (!problems.isNullOrEmpty()) {
        throw AnilistException(AnilistFailure.of(null, problems.joinToString(" ") { it.message }))
    }
    return data ?: throw AnilistException(AnilistFailure.of(null, null))
}
