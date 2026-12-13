package com.adrianlzt.cragshade

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * Galería propia, leída de MediaStore: el selector de fotos del sistema (el mismo que usa el navegador)
 * siempre quita la ubicación, aunque la app tenga ACCESS_MEDIA_LOCATION.
 * Por defecto solo enseña las panorámicas 2:1; «Ver todas» por si es una Photo Sphere parcial.
 */
class PickerActivity : Activity() {
    data class Photo(val id: Long, val name: String, val width: Int, val height: Int) {
        val uri: Uri get() = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        val isPano: Boolean get() = width > 0 && height > 0 && (width.toFloat() / height) in 1.9f..2.1f
    }

    private val loader = Executors.newFixedThreadPool(3)
    private val thumbs = object : LruCache<Long, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap) = value.byteCount
    }
    private var all = listOf<Photo>()
    private var showAll = false
    private lateinit var grid: GridView
    private lateinit var info: TextView
    private lateinit var toggle: Button
    private lateinit var more: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pad = (12 * resources.displayMetrics.density).toInt()
        val title = TextView(this).apply {
            text = getString(R.string.picker_title)
            textSize = 20f
            setTextColor(Color.WHITE)
            setPadding(pad, pad, pad, 0)
        }
        info = TextView(this).apply { setPadding(pad, pad / 2, pad, pad / 2); setTextColor(Color.LTGRAY) }
        toggle = Button(this).apply { setOnClickListener { showAll = !showAll; refresh() } }
        more = Button(this).apply {
            text = "Elegir más fotos"
            setOnClickListener {
                requestPermissions(arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED), 1)
            }
        }
        // Si la foto solo está en la nube, MediaStore no la ve: se la pedimos a Google Fotos, que entrega el original.
        val photos = Button(this).apply {
            text = "Google Fotos"
            setOnClickListener {
                val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/jpeg").setPackage(GOOGLE_PHOTOS)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                @Suppress("DEPRECATION")
                try { startActivityForResult(i, REQ_PHOTOS) } catch (_: Exception) { visibility = View.GONE }
            }
            visibility = if (runCatching { packageManager.getPackageInfo(GOOGLE_PHOTOS, 0) }.isSuccess) View.VISIBLE else View.GONE
        }
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(pad, 0, pad, 0)
            addView(photos)
            addView(more)
            addView(toggle)
        }
        grid = GridView(this).apply {
            numColumns = 2
            horizontalSpacing = pad / 2
            verticalSpacing = pad / 2
            setPadding(pad / 2, pad / 2, pad / 2, pad / 2)
            clipToPadding = false
            setOnItemClickListener { _, _, pos, _ ->
                val p = shown()[pos]
                setResult(RESULT_OK, Intent().setData(p.uri).putExtra(EXTRA_NAME, p.name))
                finish()
            }
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(info)
            addView(buttons)
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars())
            // Sin barra de título propia: la de estado va encima del contenido (borde a borde).
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(root)
        load()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode != REQ_PHOTOS || resultCode != RESULT_OK || uri == null) return
        val name = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull() ?: "foto.jpg"
        setResult(RESULT_OK, Intent().setData(uri).putExtra(EXTRA_NAME, name).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        finish()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) = load()

    private fun isPartialAccess() = Build.VERSION.SDK_INT >= 34 &&
        checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED &&
        checkSelfPermission(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED

    private fun load() {
        loader.execute {
            val list = query()
            runOnUiThread {
                all = list
                showAll = list.none { it.isPano }
                refresh()
            }
        }
    }

    private fun query(): List<Photo> {
        val cols = arrayOf(
            MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.WIDTH, MediaStore.Images.Media.HEIGHT,
        )
        val out = mutableListOf<Photo>()
        try {
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cols,
                MediaStore.Images.Media.MIME_TYPE + " = ?", arrayOf("image/jpeg"),
                MediaStore.Images.Media.DATE_TAKEN + " DESC, " + MediaStore.Images.Media.DATE_ADDED + " DESC",
            )?.use { c ->
                while (c.moveToNext() && out.size < 3000) {
                    out += Photo(c.getLong(0), c.getString(1) ?: "foto.jpg", c.getInt(2), c.getInt(3))
                }
            }
        } catch (_: SecurityException) {
        }
        return out
    }

    private fun shown() = if (showAll) all else all.filter { it.isPano }

    private fun refresh() {
        val panos = all.count { it.isPano }
        info.text = when {
            all.isEmpty() -> "No veo ninguna foto guardada en el móvil. Si están solo en la nube, usa «Google Fotos». Si no, dale permiso para ver las fotos (Ajustes → Apps → CragShade → Permisos)."
            showAll -> "Fotos JPEG guardadas en el móvil: " + all.size + ". Si la tuya solo está en la nube (Google Fotos liberó espacio), usa «Google Fotos»."
            else -> "Fotos esféricas (2:1) guardadas en el móvil: " + panos + " de " + all.size + ". ¿No está la tuya? «Ver todas» o «Google Fotos»."
        }
        toggle.text = if (showAll) "Solo 360" else "Ver todas"
        toggle.visibility = if (all.isEmpty()) View.GONE else View.VISIBLE
        more.visibility = if (isPartialAccess()) View.VISIBLE else View.GONE
        grid.adapter = Adapter(shown())
    }

    private inner class Adapter(val items: List<Photo>) : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = items[position].id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val view = (convertView as? ImageView) ?: ImageView(this@PickerActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                setBackgroundColor(Color.DKGRAY)
            }
            val w = (parent.width - parent.paddingLeft - parent.paddingRight) / 2
            view.layoutParams = AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxOf(w / 2, 120))
            val p = items[position]
            view.tag = p.id
            val cached = thumbs.get(p.id)
            view.setImageBitmap(cached)
            if (cached == null) loader.execute {
                val bmp = try {
                    contentResolver.loadThumbnail(p.uri, Size(512, 256), null)
                } catch (_: Exception) {
                    null
                } ?: return@execute
                thumbs.put(p.id, bmp)
                runOnUiThread { if (view.tag == p.id) view.setImageBitmap(bmp) }
            }
            return view
        }
    }

    override fun onDestroy() {
        loader.shutdownNow()
        super.onDestroy()
    }

    companion object {
        const val EXTRA_NAME = "name"
        private const val REQ_PHOTOS = 10
        private const val GOOGLE_PHOTOS = "com.google.android.apps.photos"
    }
}
