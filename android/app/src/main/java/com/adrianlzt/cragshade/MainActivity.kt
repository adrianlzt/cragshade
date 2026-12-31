package com.adrianlzt.cragshade

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets
import android.widget.FrameLayout
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import java.io.File
import java.util.concurrent.Executors

/**
 * La web de CragShade dentro de un WebView, con dos diferencias que el navegador no puede tener:
 *  - El selector de fotos entrega el fichero original, con su ubicación (ver OriginalPhotos).
 *  - Se puede «Compartir» una foto desde la galería hacia la app.
 * Todo lo demás (orientar con el sol o la brújula, publicar) lo hace la propia web, sin duplicar nada.
 */
class MainActivity : Activity() {
    private lateinit var web: WebView
    private lateinit var compass: NativeCompass
    private val base = Uri.parse(BuildConfig.BASE_URL)
    private val io = Executors.newSingleThreadExecutor()

    private var fileCallback: ValueCallback<Array<Uri>>? = null
    private var geoOrigin: String? = null
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var pendingMedia: (() -> Unit)? = null
    private var cameraRequest: PermissionRequest? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#1D2A36"))
        // targetSdk 35 dibuja de borde a borde: dejamos sitio a las barras del sistema y al teclado. El padding va
        // en un contenedor porque el WebView no lo respeta.
        val root = FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#1D2A36"))
        root.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsets.CONSUMED
        }

        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            // La web oculta el aviso de «bájate la app» si ve esta marca.
            userAgentString = userAgentString + " CragShadeApp/" + BuildConfig.VERSION_NAME
        }
        compass = NativeCompass(this, web)
        web.addJavascriptInterface(compass, "CragShadeNative")
        web.webViewClient = Client()
        web.webChromeClient = Chrome()

        if (savedInstanceState != null) web.restoreState(savedInstanceState)
        if (!handleShare(intent) && savedInstanceState == null && !handleLink(intent)) web.loadUrl(base.toString())
    }

    override fun onPause() {
        super.onPause()
        compass.onPause()
    }

    override fun onResume() {
        super.onResume()
        compass.onResume()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (!handleShare(intent)) handleLink(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (web.canGoBack()) web.goBack() else @Suppress("DEPRECATION") super.onBackPressed()
    }

    // --- Enlaces a la web (desde el navegador o una notificación) ----------------------------------------

    private fun handleLink(intent: Intent?): Boolean {
        val url = intent?.data ?: return false
        if (intent.action != Intent.ACTION_VIEW || url.scheme != "https" || url.host != base.host) return false
        // Si solo cambia lo de detrás de «#», el WebView no recarga y la web no vería los datos nuevos.
        val fresh = base.buildUpon().path("/").appendQueryParameter("abrir", System.currentTimeMillis().toString())
        web.loadUrl(fresh.encodedFragment(url.encodedFragment).build().toString())
        return true
    }

    // --- «Compartir» desde la galería -------------------------------------------------------------------

    private fun handleShare(intent: Intent?): Boolean {
        if (intent?.action != Intent.ACTION_SEND) return false
        @Suppress("DEPRECATION")
        val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) ?: return false
        intent.action = null // que al girar la pantalla no se vuelva a procesar
        withMediaPermissions {
            io.execute {
                OriginalPhotos.clear(this)
                val copy = OriginalPhotos.copy(this, uri, SHARED_NAME)
                runOnUiThread {
                    if (copy == null) {
                        Toast.makeText(this, "No se pudo leer la foto", Toast.LENGTH_LONG).show()
                        web.loadUrl(base.toString())
                    } else {
                        toastLocation(copy)
                        val fragment = "/upload?shared=" + System.currentTimeMillis()
                        web.loadUrl(base.buildUpon().encodedFragment(fragment).build().toString())
                    }
                }
            }
        }
        return true
    }

    // --- Selector de fotos con la ubicación original ---------------------------------------------------

    private fun openPicker() {
        withMediaPermissions {
            @Suppress("DEPRECATION")
            startActivityForResult(Intent(this, PickerActivity::class.java), REQ_PICK)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_PICK) return
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            finishFileChooser(null)
            return
        }
        val name = data.getStringExtra(PickerActivity.EXTRA_NAME)?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "foto.jpg"
        io.execute {
            OriginalPhotos.clear(this)
            val copy = OriginalPhotos.copy(this, uri, name)
            runOnUiThread {
                if (copy != null) toastLocation(copy)
                finishFileChooser(copy?.file)
            }
        }
    }

    private fun finishFileChooser(file: File?) {
        fileCallback?.onReceiveValue(file?.let { arrayOf(Uri.fromFile(it)) })
        fileCallback = null
    }

    private fun toastLocation(copy: OriginalPhotos.Copy) {
        val text = if (copy.hasLocation) "Foto con ubicación"
        else "La foto no tiene ubicación guardada: tendrás que marcarla en el mapa"
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
    }

    // --- Permisos ---------------------------------------------------------------------------------------

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    /** Pide (si faltan) leer fotos y su ubicación; sigue en cualquier caso: sin permiso, la web pedirá el punto. */
    private fun withMediaPermissions(then: () -> Unit) {
        val ask = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= 33) {
            val partial = Build.VERSION.SDK_INT >= 34 && granted(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
            if (!granted(Manifest.permission.READ_MEDIA_IMAGES) && !partial) {
                ask += Manifest.permission.READ_MEDIA_IMAGES
                if (Build.VERSION.SDK_INT >= 34) ask += Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            }
        } else if (!granted(Manifest.permission.READ_EXTERNAL_STORAGE)) {
            ask += Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (!granted(Manifest.permission.ACCESS_MEDIA_LOCATION)) ask += Manifest.permission.ACCESS_MEDIA_LOCATION
        if (ask.isEmpty()) {
            then()
            return
        }
        pendingMedia = then
        requestPermissions(ask.toTypedArray(), REQ_MEDIA)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        when (requestCode) {
            REQ_MEDIA -> {
                if (!granted(Manifest.permission.ACCESS_MEDIA_LOCATION)) {
                    Toast.makeText(this, "Sin el permiso de ubicación de las fotos no se puede leer dónde se hicieron", Toast.LENGTH_LONG).show()
                }
                pendingMedia?.invoke()
                pendingMedia = null
            }
            REQ_CAMERA -> {
                val req = cameraRequest
                cameraRequest = null
                if (granted(Manifest.permission.CAMERA)) req?.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else req?.deny()
            }
            REQ_GEO -> {
                val ok = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
                geoCallback?.invoke(geoOrigin, ok, false)
                geoCallback = null
            }
        }
    }

    // --- WebView ----------------------------------------------------------------------------------------

    private inner class Client : WebViewClient() {
        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            compass.reset()
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            if (url.host == base.host) return false
            // Enlaces de fuera (mapas, etc.): al navegador.
            try {
                startActivity(Intent(Intent.ACTION_VIEW, url))
            } catch (_: ActivityNotFoundException) {
            }
            return true
        }

        // La foto compartida se la damos a la web en una URL de su mismo origen (ver Upload.svelte).
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            if (url.host != base.host || url.path != "/__app/shared.jpg") return null
            val file = File(OriginalPhotos.dir(this@MainActivity), SHARED_NAME)
            if (!file.exists()) return WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null)
            return WebResourceResponse("image/jpeg", null, file.inputStream())
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowFileChooser(
            view: WebView,
            callback: ValueCallback<Array<Uri>>,
            params: FileChooserParams,
        ): Boolean {
            fileCallback?.onReceiveValue(null)
            fileCallback = callback
            openPicker()
            return true
        }

        // Cámara para el modo live (getUserMedia), solo para nuestra web.
        override fun onPermissionRequest(request: PermissionRequest) {
            val wantsVideo = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
            if (request.origin.host != base.host || !wantsVideo) {
                request.deny()
                return
            }
            if (granted(Manifest.permission.CAMERA)) {
                request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                return
            }
            cameraRequest?.deny()
            cameraRequest = request
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQ_CAMERA)
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            val perms = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (perms.any { granted(it) }) {
                callback.invoke(origin, true, false)
                return
            }
            geoOrigin = origin
            geoCallback = callback
            requestPermissions(perms, REQ_GEO)
        }
    }

    companion object {
        private const val REQ_PICK = 1
        private const val REQ_MEDIA = 2
        private const val REQ_GEO = 3
        private const val REQ_CAMERA = 4
        const val SHARED_NAME = "compartida.jpg"
    }
}
