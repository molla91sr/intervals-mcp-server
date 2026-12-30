package app.kcalwatch.data

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** The site answered with an error status. */
class HttpException(val status: Int) : IOException("HTTP $status")

val AppJson = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    // Ids come as numbers from one endpoint and as text from another.
    isLenient = true
}

class Http(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build(),
) {
    /** For a change: the status alone says whether it was taken. */
    suspend fun send(request: Request) = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { if (!it.isSuccessful) throw HttpException(it.code) }
    }

    suspend fun <T> fetch(request: Request, shape: DeserializationStrategy<T>): T =
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw HttpException(response.code)
                val body = response.body?.string().orEmpty()
                try {
                    AppJson.decodeFromString(shape, body)
                } catch (e: SerializationException) {
                    throw IOException("Unexpected answer from ${request.url.host}", e)
                }
            }
        }
}
