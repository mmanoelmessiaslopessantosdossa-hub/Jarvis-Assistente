package com.jarvis.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.content.ContentValues
import android.provider.MediaStore
import android.util.Base64
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebView
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var web: WebView
    private var tts: TextToSpeech? = null
    private var sr: SpeechRecognizer? = null

    private val urlRemota = "http://127.0.0.1:8080/jarvis_ui/index.html"
    private val urlLocal = "file:///android_asset/www/index.html"
    private val urlServidor = "http://127.0.0.1:8765/perguntar"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA), 1)

        web = WebView(this)
        setContentView(web)
        web.setBackgroundColor(0xFF000000.toInt())
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.settings.allowFileAccess = true
        web.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                runOnUiThread { request.grant(request.resources) }
            }
        }
        web.addJavascriptInterface(Bridge(), "Android")

        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale("pt", "BR")
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) { js("onFalaInicio()") }
                    override fun onDone(id: String?) { js("onFalaFim()") }
                    @Deprecated("Deprecated in Java")
                    override fun onError(id: String?) { js("onFalaFim()") }
                })
            }
        }

        Thread {
            var alvo = urlLocal
            try {
                val c = URL(urlRemota).openConnection() as HttpURLConnection
                c.connectTimeout = 800
                c.readTimeout = 800
                if (c.responseCode == 200) alvo = urlRemota
                c.disconnect()
            } catch (e: Exception) { }
            runOnUiThread { web.loadUrl(alvo) }
        }.start()
    }

    private fun js(code: String) {
        runOnUiThread { web.evaluateJavascript(code, null) }
    }

    inner class Bridge {
        @JavascriptInterface
        fun perguntar(texto: String) {
            Thread {
                var resp: String
                try {
                    val c = URL(urlServidor).openConnection() as HttpURLConnection
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.connectTimeout = 5000
                    c.readTimeout = 60000
                    c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    val corpo = JSONObject().put("pergunta", texto).toString()
                    c.outputStream.use { it.write(corpo.toByteArray(Charsets.UTF_8)) }
                    val bruto = c.inputStream.bufferedReader(Charsets.UTF_8).readText()
                    resp = JSONObject(bruto).optString("resposta", bruto)
                } catch (e: Exception) {
                    resp = "Chefe, nao consegui falar com o servidor. Confira se o Termux esta rodando."
                }
                js("onResposta(" + JSONObject.quote(resp) + ")")
            }.start()
        }

        @JavascriptInterface
        fun falar(texto: String) {
            runOnUiThread { tts?.speak(texto, TextToSpeech.QUEUE_FLUSH, null, "jarvis") }
        }

        @JavascriptInterface
        fun calar() {
            runOnUiThread { tts?.stop() }
        }

        @JavascriptInterface
        fun ouvir() {
            runOnUiThread {
                sr?.destroy()
                sr = SpeechRecognizer.createSpeechRecognizer(this@MainActivity)
                sr?.setRecognitionListener(object : RecognitionListener {
                    override fun onResults(r: Bundle?) {
                        val t = r?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
                        js("onFala(" + JSONObject.quote(t) + ")")
                    }
                    override fun onError(e: Int) { js("onErroVoz(" + e + ")") }
                    override fun onRmsChanged(rms: Float) { js("onNivel(" + rms + ")") }
                    override fun onReadyForSpeech(p: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onBufferReceived(b: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(p: Bundle?) {}
                    override fun onEvent(t: Int, p: Bundle?) {}
                })
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "pt-BR")
                sr?.startListening(i)
            }
        }

        @JavascriptInterface
        fun salvarFoto(b64: String): Boolean {
            return try {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                val v = ContentValues()
                v.put(MediaStore.Images.Media.DISPLAY_NAME, "Jarvis_" + System.currentTimeMillis() + ".jpg")
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Jarvis")
                val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v)
                if (uri == null) {
                    false
                } else {
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    true
                }
            } catch (e: Exception) { false }
        }

        @JavascriptInterface
        fun pararOuvir() {
            runOnUiThread { sr?.stopListening() }
        }
    }

    override fun onDestroy() {
        sr?.destroy()
        tts?.shutdown()
        super.onDestroy()
    }
}
