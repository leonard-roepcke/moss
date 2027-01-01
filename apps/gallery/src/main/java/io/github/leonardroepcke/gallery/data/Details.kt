package io.github.leonardroepcke.gallery.data

import android.content.Context
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.os.Build
import android.provider.MediaStore
import io.github.leonardroepcke.gallery.core.Media
import io.github.leonardroepcke.gallery.core.PlaceOnMap
import io.github.leonardroepcke.gallery.core.placeFromText

data class Details(val camera: String?, val settings: String?, val place: PlaceOnMap?)

fun readDetails(context: Context, media: Media): Details = runCatching {
    if (media.video) videoDetails(context, media) else imageDetails(context, media)
}.getOrDefault(Details(null, null, null))

private fun imageDetails(context: Context, media: Media): Details {
    val exif = open(context, media) ?: return Details(null, null, null)
    val position = FloatArray(2)
    val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim()?.ifEmpty { null }
    return Details(model, exposure(exif), if (exif.getLatLong(position)) PlaceOnMap(position[0].toDouble(), position[1].toDouble()) else null)
}

private fun open(context: Context, media: Media): ExifInterface? {
    val exact = media.source == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
    val original = if (exact) runCatching { context.contentResolver.openInputStream(MediaStore.setRequireOriginal(media.uri)) }.getOrNull() else null
    return (original ?: context.contentResolver.openInputStream(media.uri))?.use(::ExifInterface)
}

private fun exposure(exif: ExifInterface): String? {
    val seconds = exif.getAttributeDouble(ExifInterface.TAG_EXPOSURE_TIME, 0.0)
    val aperture = exif.getAttributeDouble(ExifInterface.TAG_F_NUMBER, 0.0)
    val speed = exif.getAttributeInt(ExifInterface.TAG_ISO_SPEED_RATINGS, 0)
    return listOfNotNull(
        if (seconds <= 0) null else if (seconds < 1) "1/${Math.round(1 / seconds)} s" else "%.1f s".format(seconds),
        if (aperture > 0) "f/%.1f".format(aperture) else null,
        if (speed > 0) "ISO $speed" else null,
    ).joinToString(" · ").ifEmpty { null }
}

private fun videoDetails(context: Context, media: Media): Details {
    val retriever = MediaMetadataRetriever()
    try {
        val exact = if (media.source == null) MediaStore.setRequireOriginal(media.uri) else media.uri
        runCatching { retriever.setDataSource(context, exact) }.getOrElse { retriever.setDataSource(context, media.uri) }
        return Details(null, null, retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_LOCATION)?.let(::placeFromText))
    } finally {
        retriever.release()
    }
}
