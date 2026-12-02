package app.futuremagic.tts

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.view.View
import android.widget.*
import java.util.Locale
import java.util.concurrent.Executors

class Settings : Activity() {
    private lateinit var body: LinearLayout
    private lateinit var rows: LinearLayout
    private lateinit var status: TextView
    private lateinit var play: Button
    private var preview: TextToSpeech? = null
    private var probe: TextToSpeech? = null
    private var generation = 0
    private val ui = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val routes by lazy { getSharedPreferences("routes", MODE_PRIVATE) }
    private val voices by lazy { getSharedPreferences("voices", MODE_PRIVATE) }
    private var engines: Map<String, String> = emptyMap()
    private val arabic = Locale.forLanguageTag("ar")

    private fun label(text: String) {
        body.addView(TextView(this).apply {
            this.text = text
            textSize = 20f
            isAccessibilityHeading = true
        })
    }

    private fun button(parent: LinearLayout, title: String, action: () -> Unit): Button =
        Button(this).also { b ->
            b.text = title
            b.isAllCaps = false
            b.setOnClickListener { action() }
            parent.addView(b)
        }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        title = "Future Magic TTS"
        Diagnostics.init(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            val pad = (16 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad, pad, pad)
        }
        setContentView(ScrollView(this).apply { addView(body) })
        label("محرّك النطق لكل لغة")
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(rows)
        button(body, "إضافة لغة") {
            val tags = Locale.getISOLanguages().sortedBy(::name)
            AlertDialog.Builder(this).setTitle("اختر اللغة")
                .setItems(tags.map(::name).toTypedArray()) { _, i -> chooseEngine(tags[i]) }.show()
        }
        label("تجربة الأصوات قبل تغيير محرّك الهاتف")
        val sample = EditText(this).apply {
            hint = "النص المراد نطقه"
            setText("افتح Settings ثم اختر 中文")
        }
        body.addView(sample)
        status = TextView(this).apply { accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE }
        play = button(body, "استمع إلى التجربة") {
            val value = sample.text.toString()
            if (value.isBlank()) status.text = "اكتب نصًا للتجربة"
            else if (preview?.speak(value, TextToSpeech.QUEUE_FLUSH, null, "preview") != TextToSpeech.SUCCESS)
                status.text = "تعذّر بدء التجربة"
        }
        play.isEnabled = false
        button(body, "إيقاف التجربة") { preview?.stop() }
        body.addView(status)
        button(body, "آخر طلب قراءة من خارج التطبيق") { report("آخر طلب خارجي", Engine.lastExternal) }
        button(body, "آخر طلب معاينة") { report("آخر معاينة", Engine.lastPreview) }
        button(body, "عرض سجل الاستخدام") { report("سجل الاستخدام", Diagnostics.read(this)) }
        button(body, "نسخ سجل الاستخدام") {
            val clipboard = getSystemService(android.content.ClipboardManager::class.java)
            clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("Future Magic TTS", Diagnostics.read(this)))
            status.text = "تم نسخ سجل الاستخدام"
        }
        button(body, "مشاركة سجل الاستخدام") {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, Diagnostics.read(this@Settings))
            }
            startActivity(Intent.createChooser(intent, "مشاركة سجل الاستخدام"))
        }
        button(body, "فتح إعدادات تحويل النص إلى كلام") {
            try { startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
            catch (_: ActivityNotFoundException) { status.text = "ابحث في إعدادات الهاتف عن تحويل النص إلى كلام" }
        }
        preview = TextToSpeech(this, { result -> ui.post {
            if (!isDestroyed) {
                play.isEnabled = result == TextToSpeech.SUCCESS
                if (!play.isEnabled) status.text = "تعذّر تشغيل المحرّك"
                preview?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) {}
                    @Deprecated("Android callback")
                    override fun onError(id: String?) {
                        ui.post { if (!isDestroyed) status.text = "تعذّر النطق. تحقق من الصوت المختار." }
                    }
                })
            }
        } }, packageName)
    }

    override fun onResume() {
        super.onResume()
        engines = Engines.list(this)
        refresh()
    }

    private fun report(title: String, message: String) {
        AlertDialog.Builder(this).setTitle(title).setMessage(message).setPositiveButton("إغلاق", null).show()
    }

    private fun name(tag: String) = Locale.forLanguageTag(tag).getDisplayLanguage(arabic)

    private fun refresh() {
        rows.removeAllViews()
        for (lang in setOf("ar", "en", "zh") + routes.all.keys) {
            val pkg = routes.getString(lang, "").orEmpty()
            val engine = if (pkg.isEmpty()) "تلقائي" else engines[pkg] ?: "المحرّك غير مثبّت"
            button(rows, "${name(lang)}، المحرّك: $engine") { chooseEngine(lang) }
            if (pkg in engines) {
                val saved = voices.getString(Voices.key(lang, pkg), "").orEmpty().ifEmpty { "افتراضي" }
                button(rows, "صوت ${name(lang)} في $engine، $saved") { chooseVoice(lang, pkg) }
            }
        }
        if (engines.isEmpty()) status.text = "ثبّت محرّك نطق وأصواته أولًا، ثم ارجع إلى التطبيق."
    }

    private fun chooseEngine(lang: String) {
        val keys = listOf("") + engines.keys
        val names = keys.map { engines[it] ?: "تلقائي" }.toTypedArray()
        AlertDialog.Builder(this).setTitle("محرّك ${name(lang)}")
            .setSingleChoiceItems(names, keys.indexOf(routes.getString(lang, ""))) { dialog, index ->
                routes.edit().putString(lang, keys[index]).apply()
                dialog.dismiss()
                refresh()
            }.show()
    }

    private fun releaseProbe() {
        generation++
        probe?.shutdown()
        probe = null
    }

    private fun chooseVoice(lang: String, pkg: String) {
        releaseProbe()
        val token = generation
        status.text = "جارٍ قراءة أصوات ${engines[pkg]}"
        probe = TextToSpeech(this, { code -> ui.post connected@{
            if (token != generation || isFinishing || isDestroyed) return@connected
            val client = probe
            if (code != TextToSpeech.SUCCESS || client == null) {
                releaseProbe()
                status.text = "تعذّر الاتصال بالمحرّك"
                return@connected
            }
            worker.execute {
                val result = runCatching { Voices.forLanguage(client, Locale.forLanguageTag(lang)) }
                ui.post {
                    if (token == generation && !isDestroyed && !isFinishing) {
                        releaseProbe()
                        result.onSuccess { showVoices(lang, pkg, it) }
                            .onFailure { status.text = "تعذّرت قراءة الأصوات" }
                    }
                }
            }
        } }, pkg)
        ui.postDelayed({
            if (token == generation) {
                releaseProbe()
                status.text = "انتهت مهلة قراءة الأصوات"
            }
        }, 10000)
    }

    private fun showVoices(lang: String, pkg: String, available: List<Voice>) {
        val key = Voices.key(lang, pkg)
        val ids = listOf("") + available.map { it.name }
        val names = listOf("صوت المحرّك الافتراضي") + available.map {
            val network = if (it.isNetworkConnectionRequired) "، يتطلب اتصالًا" else ""
            "${it.name}، ${it.locale.getDisplayName(arabic)}$network"
        }
        status.text = if (available.isEmpty()) "لم يعلن المحرّك عن أصوات فردية لهذه اللغة" else "عدد الأصوات المتاحة: ${available.size}"
        AlertDialog.Builder(this).setTitle("أصوات ${name(lang)} في ${engines[pkg]}")
            .setSingleChoiceItems(names.toTypedArray(), ids.indexOf(voices.getString(key, ""))) { dialog, index ->
                voices.edit().putString(key, ids[index]).apply()
                dialog.dismiss()
                refresh()
            }.setNegativeButton("إلغاء", null).show()
    }

    override fun onDestroy() {
        releaseProbe()
        ui.removeCallbacksAndMessages(null)
        worker.shutdownNow()
        preview?.shutdown()
        super.onDestroy()
    }
}
