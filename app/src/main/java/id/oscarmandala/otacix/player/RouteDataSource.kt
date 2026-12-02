package id.oscarmandala.otacix.player

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener

/** Memilih sumber data: file di perangkat (content/file) dibaca langsung tanpa cache; sisanya lewat jalur online + cache audio. */
class RouteDataSource(private val local: DataSource, private val remote: DataSource) : DataSource {
    private var cur: DataSource? = null

    override fun addTransferListener(transferListener: TransferListener) {
        local.addTransferListener(transferListener)
        remote.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        val s = dataSpec.uri.scheme
        val d = if (s == "content" || s == "file" || s == "android.resource") local else remote
        cur = d
        return d.open(dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = cur?.read(buffer, offset, length) ?: -1

    override fun getUri(): Uri? = cur?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = cur?.responseHeaders ?: emptyMap()

    override fun close() {
        try { cur?.close() } finally { cur = null }
    }
}
