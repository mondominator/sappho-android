package com.sappho.audiobooks.debug

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withTranslation
import com.google.gson.Gson
import com.sappho.audiobooks.domain.model.Wrap
import com.sappho.audiobooks.presentation.wrap.WrapStoryActivity
import java.io.File

/**
 * Debug-only: opens the Wrap story from a fixture in src/debug/assets/wrap,
 * with generated covers, so the story can be checked without a server.
 */
class WrapFixtureActivity : Activity() {

    // Debug fixture only: the covers are written before the story opens, on purpose.
    @SuppressLint("ThreadConstraint")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val name = intent.getStringExtra("fixture") ?: "full"
        val json = assets.open("wrap/$name.json").bufferedReader().use { it.readText() }
        val wrap = Gson().fromJson(json, Wrap::class.java)

        val dir = File(cacheDir, "wrap-fixture-covers").apply { mkdirs() }
        val books = wrap.books.map { it.id to it.title } +
            listOfNotNull(wrap.longestFinished?.let { it.id to it.title })
        books.forEach { (id, title) -> writeCover(File(dir, "$id.png"), title.orEmpty(), id) }

        startActivity(
            WrapStoryActivity.intent(this, json)
                .putExtra(WrapStoryActivity.EXTRA_DEBUG_COVER_BASE, "file://${dir.absolutePath}/")
        )
        finish()
    }

    private fun writeCover(file: File, title: String, bookId: Int) {
        val size = 600
        val (bg, accent) = COVER_COLORS[bookId % COVER_COLORS.size]
        val bitmap = createBitmap(size, size)
        val canvas = Canvas(bitmap)
        canvas.drawColor(bg)
        canvas.drawCircle(size * 0.7f, size * 0.3f, size * 0.25f, Paint().apply { color = accent; isAntiAlias = true })
        val paint = TextPaint().apply { color = Color.WHITE; textSize = 48f; isAntiAlias = true; isFakeBoldText = true }
        val layout = StaticLayout.Builder.obtain(title, 0, title.length, paint, size - 80)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(4)
            .build()
        canvas.withTranslation(40f, size * 0.6f) { layout.draw(this) }
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object {
        val COVER_COLORS = listOf(
            0xFFF2B134.toInt() to 0xFFD9480F.toInt(),
            0xFF1E88E5.toInt() to 0xFF90CAF9.toInt(),
            0xFF2E7D32.toInt() to 0xFFC5E1A5.toInt(),
            0xFF8E24AA.toInt() to 0xFFF48FB1.toInt(),
            0xFFECEFF1.toInt() to 0xFF607D8B.toInt()
        )
    }
}
