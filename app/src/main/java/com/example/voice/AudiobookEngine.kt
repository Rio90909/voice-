package com.example.voice

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.graphics.pdf.PdfRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BookChapter(
    val number: Int,
    val title: String,
    val text: String
)

data class LoadedAudiobook(
    val title: String,
    val chapters: List<BookChapter>,
    val activeChapterIndex: Int = 0
) {
    val currentChapter: BookChapter
        get() = chapters.getOrElse(activeChapterIndex) { chapters.first() }
}

/**
 * Multi-speed audiobook loader supporting .txt and .pdf documents via SAF (zero storage permission),
 * chapter detection ("go to chapter 3"), and clean paragraph splitting for live word highlighting.
 */
object AudiobookEngine {

    val defaultBook: LoadedAudiobook = LoadedAudiobook(
        title = "The Adventures of Sherlock Holmes",
        chapters = listOf(
            BookChapter(
                number = 1,
                title = "Chapter 1 — A Scandal in Bohemia",
                text = "To Sherlock Holmes she is always the woman. I have seldom heard him mention her under any other name. " +
                    "In his eyes she eclipses and predominates the whole of her sex. One night on the twentieth of March, 1888, " +
                    "I was returning from a journey to a patient, when my way led me through Baker Street."
            ),
            BookChapter(
                number = 2,
                title = "Chapter 2 — The Red-Headed League",
                text = "I had called upon my friend, Mr. Sherlock Holmes, one day in the autumn of last year and found him in deep conversation " +
                    "with a very stout, florid-faced, elderly gentleman with fiery red hair. With an apology for my intrusion, I was about to withdraw " +
                    "when Holmes pulled me abruptly into the room and closed the door behind me."
            ),
            BookChapter(
                number = 3,
                title = "Chapter 3 — A Case of Identity",
                text = "My dear fellow, said Sherlock Holmes as we sat on either side of the fire in his lodgings at Baker Street, " +
                    "life is infinitely stranger than anything which the mind of man could invent. Say go to chapter one, two, or three at any time."
            )
        )
    )

    suspend fun loadFromUri(context: Context, uri: Uri): LoadedAudiobook? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mime = resolver.getType(uri).orEmpty()
        val displayTitle = uri.lastPathSegment?.substringAfterLast('/') ?: "Document Audiobook"

        // Plain text or markdown files
        if (mime.startsWith("text") || displayTitle.endsWith(".txt", ignoreCase = true)) {
            val raw = resolver.openInputStream(uri)?.bufferedReader()?.use { it.readText().take(40_000) }
                ?: return@withContext null
            return@withContext LoadedAudiobook(
                title = displayTitle,
                chapters = splitIntoChapters(raw)
            )
        }

        // PDF files: verify page count with PdfRenderer and extract readable ASCII/UTF-8 text streams
        if (mime == "application/pdf" || displayTitle.endsWith(".pdf", ignoreCase = true)) {
            var pageCount = 0
            try {
                val pfd: ParcelFileDescriptor? = resolver.openFileDescriptor(uri, "r")
                pfd?.use { fd ->
                    PdfRenderer(fd).use { renderer ->
                        pageCount = renderer.pageCount
                    }
                }
            } catch (_: Exception) {
            }

            val bytes = resolver.openInputStream(uri)?.use { it.readBytes().take(250_000).toByteArray() }
                ?: return@withContext null
            val extracted = extractReadablePdfText(bytes)
            val finalText = if (extracted.length >= 40) {
                extracted
            } else {
                "Loaded PDF document \"$displayTitle\" ($pageCount pages). " +
                    "This PDF uses compressed or scanned image pages. For best offline audiobook playback, export as text or paste the text directly."
            }
            return@withContext LoadedAudiobook(
                title = "$displayTitle ($pageCount pages)",
                chapters = splitIntoChapters(finalText)
            )
        }

        null
    }

    fun splitIntoChapters(rawText: String): List<BookChapter> {
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) return defaultBook.chapters

        val chapterRegex = Regex("(?im)^\\s*(chapter\\s+[0-9ivxlcdm]+[^\\n]*)$")
        val matches = chapterRegex.findAll(cleaned).toList()
        if (matches.size >= 2) {
            return matches.mapIndexed { idx, match ->
                val start = match.range.last + 1
                val end = if (idx + 1 < matches.size) matches[idx + 1].range.first else cleaned.length
                val body = cleaned.substring(start, end).trim()
                BookChapter(
                    number = idx + 1,
                    title = match.groupValues[1].trim(),
                    text = body.ifBlank { match.groupValues[1].trim() }
                )
            }
        }

        // Otherwise chunk cleanly into ~900-char sections as navigable chapters
        val chunks = cleaned.chunked(950)
        return chunks.mapIndexed { idx, chunk ->
            BookChapter(
                number = idx + 1,
                title = "Chapter ${idx + 1}",
                text = chunk.trim()
            )
        }
    }

    private fun extractReadablePdfText(bytes: ByteArray): String {
        val raw = String(bytes, Charsets.ISO_8859_1)
        val regex = Regex("\\(([^()]{3,160})\\)\\s*Tj")
        val sb = StringBuilder()
        for (m in regex.findAll(raw)) {
            val piece = m.groupValues[1]
                .replace("\\(", "(")
                .replace("\\)", ")")
                .replace("\\n", " ")
                .trim()
            if (piece.any { it.isLetter() }) {
                sb.append(piece).append(' ')
            }
            if (sb.length > 15_000) break
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }
}
