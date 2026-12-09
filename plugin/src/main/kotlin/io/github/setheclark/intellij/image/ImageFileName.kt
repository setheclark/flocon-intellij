package io.github.setheclark.intellij.image

/**
 * A file name for an image: the name from the URL, with an extension the IDE recognises.
 * The extension comes from the response's [format] when it names one, because the URL often lies or has none.
 */
fun imageFileName(url: String, format: String?): String {
    val segment = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
    val base = segment.substringBeforeLast('.', missingDelimiterValue = segment).ifEmpty { "image" }
    val urlExtension = segment.substringAfterLast('.', missingDelimiterValue = "").lowercase()
    val extension = format?.lowercase()?.takeIf { it.isNotEmpty() && it.all(Char::isLetterOrDigit) }
        ?.let { if (it == "jpeg") "jpg" else it }
        ?: urlExtension.takeIf { it.isNotEmpty() && it.all(Char::isLetterOrDigit) }
    return if (extension == null) base else "$base.$extension"
}
