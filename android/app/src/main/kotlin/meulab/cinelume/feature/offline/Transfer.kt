package meulab.cinelume.feature.offline

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import meulab.cinelume.core.ApiException
import meulab.cinelume.core.Item
import meulab.cinelume.core.MediaStream
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

class NoSpaceException : IOException("no space")

/** Left free on the device so a download never fills it completely. */
const val SPARE_BYTES = 200L * 1024 * 1024

/**
 * Downloads one URL into [part], continuing a partial file with Range when [resumable].
 * Throws [ApiException] for a refusal, [NoSpaceException], or IOException for a broken transfer.
 */
class Transfer(
    private val http: OkHttpClient,
    private val authorization: String,
    private val freeSpace: (File) -> Long = { it.parentFile?.usableSpace ?: 0L },
) {
    class Progress(val bytes: Long, val total: Long?)

    suspend fun fetch(
        url: HttpUrl,
        part: File,
        validator: String?,
        expected: Long?,
        resumable: Boolean,
        estimate: Long? = null,
        onValidator: (String?) -> Unit = {},
        onProgress: (Progress) -> Unit = {},
    ) = withContext(Dispatchers.IO) {
        part.parentFile?.mkdirs()
        var have = if (resumable && part.isFile) part.length() else 0L
        if (have == 0L) part.delete()
        val request = Request.Builder().url(url).header("Authorization", authorization)
            .header("Accept-Encoding", "identity")
        if (have > 0) {
            request.header("Range", "bytes=$have-")
            validator?.let { request.header("If-Range", it) }
        }
        val call = http.newCall(request.build())
        val watcher = launch { try { awaitCancellation() } finally { call.cancel() } }
        try {
            val response = try { call.execute() } catch (e: IOException) { ensureActive(); throw ApiException.Unreachable(e) }
            response.use {
                if (it.code == 401) throw ApiException.Unauthorized()
                if (it.code == 416 && have > 0) {
                    if (contentRangeTotal(it) == have) {
                        onProgress(Progress(have, have))
                        return@withContext
                    }
                    part.delete()
                    throw IOException("range refused")
                }
                if (!it.isSuccessful) throw ApiException.Http(it.code)
                val append = it.code == 206
                if (append) {
                    val total = contentRangeTotal(it)
                    // Without a validator the size is the only proof the file is the same one.
                    val changed = contentRangeStart(it) != have || (validator == null && expected != null && total != expected)
                    if (changed) {
                        part.delete()
                        throw IOException("server file changed")
                    }
                } else {
                    have = 0
                }
                onValidator(it.header("ETag")?.takeUnless { tag -> tag.startsWith("W/") } ?: it.header("Last-Modified"))
                val length = it.body.contentLength().takeIf { n -> n >= 0 }
                val total = (if (append) contentRangeTotal(it) else null) ?: length?.plus(have)
                checkSpace(part, ((total ?: estimate ?: expected ?: 0L) - have).coerceAtLeast(0))
                var written = have
                FileOutputStream(part, append).use { out ->
                    val source = it.body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    var checkedAt = written
                    while (true) {
                        ensureActive()
                        val n = source.read(buffer)
                        if (n < 0) break
                        try {
                            out.write(buffer, 0, n)
                        } catch (e: IOException) {
                            if (freeSpace(part) < SPARE_BYTES) throw NoSpaceException()
                            throw e
                        }
                        written += n
                        if (written - checkedAt > 32L * 1024 * 1024) {
                            checkedAt = written
                            checkSpace(part, 0)
                        }
                        onProgress(Progress(written, total))
                    }
                    out.fd.sync()
                }
                if (written == 0L || (total != null && written != total)) throw IOException("incomplete")
            }
        } catch (e: IOException) {
            ensureActive()
            throw e
        } finally {
            watcher.cancel()
        }
    }

    private fun checkSpace(part: File, needed: Long) {
        if (freeSpace(part) < needed + SPARE_BYTES) throw NoSpaceException()
    }

    private fun contentRangeStart(r: Response) =
        r.header("Content-Range")?.substringAfter("bytes ", "")?.substringBefore('-')?.toLongOrNull()

    private fun contentRangeTotal(r: Response) = r.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
}

private const val AUDIO_BITRATE = 192_000

fun isAudio(item: Item) = item.type == "Audio"

/** The query of a progressive H.264/AAC MP4 transcode. */
fun transcodeQuery(bitrate: Int, mediaSourceId: String?, deviceId: String, playSessionId: String): Array<Pair<String, Any?>> = arrayOf(
    "static" to false, "container" to "mp4", "videoCodec" to "h264", "audioCodec" to "aac",
    "videoBitRate" to bitrate, "audioBitRate" to AUDIO_BITRATE, "maxAudioChannels" to 6,
    "maxWidth" to if (bitrate <= 4_000_000) 1280 else 1920,
    "allowVideoStreamCopy" to false, "allowAudioStreamCopy" to false, "enableAutoStreamCopy" to false,
    "mediaSourceId" to mediaSourceId, "deviceId" to deviceId, "playSessionId" to playSessionId,
)

/** A transcode has no size up front; this is what the free-space check works with. */
fun estimatedBytes(bitrate: Int, runtimeMs: Long): Long = (bitrate + AUDIO_BITRATE) / 8L * (runtimeMs / 1000)

fun fileExtension(container: String?, audio: Boolean): String =
    container?.substringBefore(',')?.lowercase()?.filter { it in 'a'..'z' || it in '0'..'9' }?.take(8)
        ?.ifEmpty { null } ?: if (audio) "mp3" else "mp4"

/** Text subtitles the saved file will not carry: all of them in a transcode, else the external ones. */
fun sidecarSubtitles(streams: List<MediaStream>, transcoded: Boolean): List<MediaStream> =
    streams.filter { it.type == "Subtitle" && it.isTextSubtitle && it.index >= 0 && (transcoded || it.isExternal) }

fun subtitleFileName(itemId: String, stream: MediaStream): String {
    val language = stream.language?.lowercase()?.filter { it in 'a'..'z' }?.take(3)?.ifEmpty { null } ?: "und"
    return "${safeName(itemId)}.${stream.index}.$language.srt"
}

/**
 * Whether a position watched offline should still be sent. The server wins when its position moved
 * since this device last saw it, unless it says that happened before the offline viewing.
 */
fun shouldSendPosition(baselineTicks: Long, serverTicks: Long, serverPlayedAt: Long?, watchedAt: Long): Boolean =
    serverTicks == baselineTicks || (serverPlayedAt != null && serverPlayedAt < watchedAt)
