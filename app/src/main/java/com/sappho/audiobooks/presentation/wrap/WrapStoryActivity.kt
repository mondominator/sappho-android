package com.sappho.audiobooks.presentation.wrap

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.sappho.audiobooks.BuildConfig
import com.sappho.audiobooks.data.repository.AuthRepository
import com.sappho.audiobooks.domain.model.Wrap
import com.sappho.audiobooks.presentation.theme.SapphoTheme
import com.sappho.audiobooks.util.buildCoverUrl
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject

/** Full-screen year-end story. Opened from the Home banner or the Profile entry. */
@AndroidEntryPoint
class WrapStoryActivity : ComponentActivity() {

    @Inject
    lateinit var authRepository: AuthRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        // Every card is dark, so light system bar icons throughout.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        val wrap = parseWrap(intent.getStringExtra(EXTRA_WRAP_JSON))
        if (wrap == null) {
            finish()
            return
        }
        val serverUrl = authRepository.getServerUrlSync()
        // Debug builds only: the fixture launcher points covers at bundled images.
        val debugCoverBase = if (BuildConfig.DEBUG) intent.getStringExtra(EXTRA_DEBUG_COVER_BASE) else null
        val coverUrl: (Int, Int?) -> String? = { id, width ->
            debugCoverBase?.let { "$it$id.png" } ?: serverUrl?.let { buildCoverUrl(it, id, width) }
        }

        setContent {
            SapphoTheme {
                WrapStoryScreen(
                    wrap = wrap,
                    coverUrl = coverUrl,
                    onClose = { finish() },
                    onShare = { image -> share(image, wrap.year) }
                )
            }
        }
    }

    private fun share(image: ImageBitmap, year: Int) {
        lifecycleScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { writePng(image, year) }
                val uri = FileProvider.getUriForFile(this@WrapStoryActivity, "$packageName$SHARE_AUTHORITY_SUFFIX", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    clipData = ClipData.newRawUri(null, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, "Share your $year"))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Couldn't share wrap image", e)
                Toast.makeText(this@WrapStoryActivity, "Couldn't share the image", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Throws(IOException::class)
    private fun writePng(image: ImageBitmap, year: Int): File {
        val dir = File(cacheDir, SHARE_DIR).apply { mkdirs() }
        val file = File(dir, "sappho-$year.png")
        val bitmap = image.asAndroidBitmap().let {
            if (it.config == Bitmap.Config.HARDWARE) it.copy(Bitmap.Config.ARGB_8888, false) else it
        }
        file.outputStream().use { out ->
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out)) throw IOException("PNG encode failed")
        }
        return file
    }

    companion object {
        private const val TAG = "WrapStoryActivity"
        private const val EXTRA_WRAP_JSON = "wrap_json"
        const val EXTRA_DEBUG_COVER_BASE = "debug_cover_base"
        private const val SHARE_DIR = "wrap"
        private const val SHARE_AUTHORITY_SUFFIX = ".wrapshare"
        private const val PNG_QUALITY = 100

        fun intent(context: Context, wrap: Wrap): Intent =
            intent(context, Gson().toJson(wrap))

        fun intent(context: Context, wrapJson: String): Intent =
            Intent(context, WrapStoryActivity::class.java).putExtra(EXTRA_WRAP_JSON, wrapJson)

        private fun parseWrap(json: String?): Wrap? = try {
            json?.let { Gson().fromJson(it, Wrap::class.java) }
        } catch (e: JsonParseException) {
            Log.e(TAG, "Bad wrap payload", e)
            null
        }
    }
}
