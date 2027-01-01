package id.tasirin.streaming

import android.content.Context
import com.bumptech.glide.Glide
import com.bumptech.glide.GlideBuilder
import com.bumptech.glide.Priority
import com.bumptech.glide.Registry
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.Options
import com.bumptech.glide.load.data.DataFetcher
import com.bumptech.glide.load.model.GlideUrl
import com.bumptech.glide.load.model.ModelLoader
import com.bumptech.glide.load.model.ModelLoaderFactory
import com.bumptech.glide.load.model.MultiModelLoaderFactory
import com.bumptech.glide.module.GlideModule
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Loader poster Glide lewat OkHttp (S1 challenge v0.1.63).
 *
 * Fetcher bawaan Glide (HttpURLConnection) mengirim ulang
 * semua header pada setiap redirect, termasuk token
 * room/poster, ke host tujuan redirect mana pun. Loader ini
 * memakai OkHttp dengan network interceptor pelepas token
 * yang sama dengan API/player: header token hanya sampai ke
 * host server sendiri, redirect lintas host ke CDN asing
 * berjalan tanpa token. Poster eksternal tanpa header token
 * tetap bisa redirect seperti biasa.
 */
// Wajib mengimplementasikan GlideModule (interface lama
// yang dituntut ManifestParser untuk meta-data manifest),
// BUKAN AppGlideModule: AppGlideModule hanya ditemukan
// lewat annotation processor, dan mendaftarkannya di
// meta-data membuat Glide melempar RuntimeException
// "Expected instanceof GlideModule" saat poster pertama
// dimuat (crash terus berhenti v0.1.64 di HP pemilik).
class PosterGlideModule : GlideModule {
    override fun applyOptions(context: Context, builder: GlideBuilder) {
        // Opsi bawaan Glide dipertahankan.
    }

    override fun registerComponents(context: Context, glide: Glide, registry: Registry) {
        registry.replace(GlideUrl::class.java, InputStream::class.java, PosterLoaderFactory())
    }
}

private class PosterLoaderFactory : ModelLoaderFactory<GlideUrl, InputStream> {
    private companion object {
        const val CONNECT_TIMEOUT_SEC = 5L
        const val READ_TIMEOUT_SEC = 10L
        const val CALL_TIMEOUT_SEC = 15L
    }

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
        .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
        .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
        .addNetworkInterceptor(HttpGuard.tokenStripInterceptor())
        .build()

    override fun build(multiFactory: MultiModelLoaderFactory): ModelLoader<GlideUrl, InputStream> =
        PosterLoader(client)

    override fun teardown() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}

private class PosterLoader(private val client: OkHttpClient) : ModelLoader<GlideUrl, InputStream> {
    override fun buildLoadData(
        model: GlideUrl,
        width: Int,
        height: Int,
        options: Options
    ): ModelLoader.LoadData<InputStream> = ModelLoader.LoadData(model, PosterFetcher(client, model))

    override fun handles(model: GlideUrl): Boolean = true
}

private class PosterFetcher(private val client: OkHttpClient, private val model: GlideUrl) :
    DataFetcher<InputStream> {
    @Volatile
    private var call: Call? = null

    @Volatile
    private var stream: InputStream? = null

    override fun loadData(priority: Priority, callback: DataFetcher.DataCallback<in InputStream>) {
        val builder = Request.Builder().url(model.toStringUrl())
        for ((name, value) in model.headers) {
            builder.header(name, value)
        }
        val current = client.newCall(builder.build())
        call = current
        try {
            val response = current.execute()
            val body = response.body
            if (!response.isSuccessful || body == null) {
                response.close()
                callback.onLoadFailed(IOException("poster HTTP ${response.code}"))
                return
            }
            val input = body.byteStream()
            stream = input
            callback.onDataReady(input)
        } catch (e: IOException) {
            callback.onLoadFailed(e)
        }
    }

    override fun cleanup() {
        runCatching { stream?.close() }
        stream = null
    }

    override fun cancel() {
        call?.cancel()
    }

    override fun getDataClass(): Class<InputStream> = InputStream::class.java

    override fun getDataSource(): DataSource = DataSource.REMOTE
}
