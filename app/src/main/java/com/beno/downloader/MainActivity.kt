package com.beno.downloader

import android.app.Activity
import android.app.DownloadManager
import android.content.*
import android.graphics.Color
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.*
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.*
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import kotlin.concurrent.thread

private val BG = Color.parseColor("#12131A")
private val CARD = Color.parseColor("#21232E")
private val OFF = Color.parseColor("#2E303E")
private val BLUE = Color.parseColor("#1EA0F0")
private val MUTED = Color.parseColor("#969AAC")
private val YELLOW = Color.parseColor("#F0C432")

class MainActivity : Activity() {
    private lateinit var link: EditText
    private lateinit var from: EditText
    private lateinit var to: EditText
    private lateinit var percent: TextView
    private lateinit var status: TextView
    private lateinit var bar: ProgressBar
    private lateinit var go: TextView
    private lateinit var check: TextView
    private val modes = mutableListOf<TextView>()
    private val quals = mutableListOf<TextView>()
    private val checked = BooleanArray(3)
    private var mode = 0
    private var quality = 0
    private var busy = false
    @Volatile private var cancelled = false
    private var ready = false

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun shape(color: Int, radius: Int = 22) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radius).toFloat() }

    private fun label(text: String, size: Float = 14f, color: Int = Color.WHITE) = TextView(this).apply {
        this.text = text; textSize = size; setTextColor(color); gravity = Gravity.CENTER
    }
    private fun button(text: String, color: Int = CARD, action: () -> Unit) = label(text).apply {
        background = shape(color); setPadding(dp(8), dp(10), dp(8), dp(10)); setOnClickListener { action() }
    }
    private fun input(hint: String) = EditText(this).apply {
        this.hint = hint; textSize = 14f; setTextColor(Color.WHITE); setHintTextColor(MUTED)
        background = shape(OFF, 14); setPadding(dp(12), dp(10), dp(12), dp(10)); gravity = Gravity.CENTER
    }
    private fun row(parent: LinearLayout, vararg views: View) {
        val r = LinearLayout(this)
        views.forEach { r.addView(it, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), 0, dp(3), 0) }) }
        add(parent, r)
    }
    private fun add(parent: LinearLayout, view: View, height: Int = -2) =
        parent.addView(view, LinearLayout.LayoutParams(-1, height).apply { setMargins(0, dp(5), 0, dp(5)) })
    private fun mark(list: List<TextView>, selected: Int) =
        list.forEachIndexed { i, v -> v.background = shape(if (i == selected) BLUE else CARD) }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(14), dp(14), dp(24)) }
        setContentView(ScrollView(this).apply { setBackgroundColor(BG); addView(page) })

        add(page, label("Beno Downloader", 24f))
        link = input("الصق رابط الفيديو هنا")
        add(page, link)
        add(page, button("لصق") {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            link.setText(clip?.getItemAt(0)?.coerceToText(this)?.toString() ?: "")
        })
        check = button("فحص الجودات المتاحة") { checkFormats() }
        add(page, check)

        val names = listOf("▶\nفيديو", "🔇\nبدون صوت", "🎵\nMP3", "〰\nWAV", "🎧\nM4A", "🖼\nصورة")
        names.forEachIndexed { i, n -> modes.add(button(n) { mode = i; mark(modes, i) }) }
        row(page, modes[0], modes[1], modes[2]); row(page, modes[3], modes[4], modes[5])
        listOf("الأعلى", "2160p", "1440p", "1080p", "720p", "480p", "360p")
            .forEachIndexed { i, n -> quals.add(button(n) { quality = i; mark(quals, i) }) }
        row(page, quals[0], quals[1], quals[2], quals[3]); row(page, quals[4], quals[5], quals[6])
        mark(modes, 0); mark(quals, 0)

        from = input("قص من  0:00"); to = input("إلى  1:30")
        row(page, from, to)
        val options = listOf("ترجمة", "صورة الغلاف", "قائمة تشغيل").mapIndexed { i, n ->
            val v = button(n) {}
            v.setOnClickListener { checked[i] = !checked[i]; v.background = shape(if (checked[i]) BLUE else CARD) }
            v
        }
        row(page, options[0], options[1], options[2])

        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; background = shape(CARD); setPadding(dp(16), dp(10), dp(16), dp(10)) }
        percent = label("0%", 24f); status = label("بجهز المحرك...", 13f, MUTED)
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressDrawable = LayerDrawable(arrayOf(shape(OFF), ClipDrawable(shape(YELLOW), Gravity.START, ClipDrawable.HORIZONTAL))).apply {
                setId(0, android.R.id.background); setId(1, android.R.id.progress)
            }
        }
        add(card, percent); add(card, bar, dp(16)); add(card, status)
        add(page, card)

        go = button("⬇  تحميل", BLUE) { download() }
        go.textSize = 18f
        add(page, go)
        row(page, button("إيقاف") { cancelled = true; YoutubeDL.getInstance().destroyProcessById("beno") },
            button("فتح التحميلات") { startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS)) })

        shared(intent)
        background {
            YoutubeDL.getInstance().init(applicationContext)
            FFmpeg.getInstance().init(applicationContext)
            ready = true
            say("بحدّث أداة التحميل...")
            try { YoutubeDL.getInstance().updateYoutubeDL(applicationContext, YoutubeDL.UpdateChannel.STABLE) } catch (e: Exception) { }
            say("جاهز")
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); shared(intent) }
    private fun shared(i: Intent) { i.getStringExtra(Intent.EXTRA_TEXT)?.let { link.setText(it) } }

    private fun say(text: String) = runOnUiThread { status.text = text }
    private fun progress(value: Int) = runOnUiThread { bar.progress = value; percent.text = "$value%" }

    private fun background(job: () -> Unit) {
        if (busy) return
        busy = true; cancelled = false; go.alpha = .5f; check.alpha = .5f
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            try { job() } catch (e: Throwable) { say(if (cancelled) "تم الإيقاف" else "خطأ: " + (e.message ?: e.toString()).takeLast(400)) }
            runOnUiThread {
                busy = false; go.alpha = 1f; check.alpha = 1f
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    private fun url(): String? {
        val u = Regex("https?://\\S+").find(link.text.toString())?.value
        if (u == null) say("حط رابط الأول")
        if (!ready) { say("استنى المحرك يجهز"); return null }
        return u
    }

    private fun checkFormats() {
        val u = url() ?: return
        background {
            say("بفحص الرابط...")
            val request = YoutubeDLRequest(u)
            request.addOption("--no-playlist")
            request.addOption("--print", "%(formats.:.height)j")
            val out = YoutubeDL.getInstance().execute(request).out
            val line = out.lines().lastOrNull { it.startsWith("[") } ?: ""
            val heights = Regex("\\d+").findAll(line).map { it.value }.toSet()
            runOnUiThread {
                quals.drop(1).forEach {
                    val has = it.text.toString().removeSuffix("p") in heights
                    it.isEnabled = has; it.alpha = if (has) 1f else .3f
                }
                quality = 0; mark(quals, 0)
            }
            say(if (heights.isEmpty()) "ملقتش جودات" else "الجودات المتاحة هي المنورة")
        }
    }

    private fun download() {
        val u = url() ?: return
        val m = mode
        val height = if (quality == 0) "" else quals[quality].text.toString().removeSuffix("p")
        val start = from.text.toString().trim()
        val end = to.text.toString().trim()
        val opts = checked.copyOf()
        background {
            val work = File(getExternalFilesDir(null), "work")
            work.deleteRecursively(); work.mkdirs()
            val r = YoutubeDLRequest(u)
            r.addOption(if (opts[2]) "--yes-playlist" else "--no-playlist")
            val sort = (if (height.isEmpty()) "res" else "res:$height") + ",vcodec:h264,acodec:m4a"
            when (m) {
                0 -> { r.addOption("-f", "bv*+ba/b"); r.addOption("-S", sort); r.addOption("--merge-output-format", "mp4") }
                1 -> { r.addOption("-f", "bv/bv*"); r.addOption("-S", sort); r.addOption("--remux-video", "mp4") }
                5 -> r.addOption("--skip-download")
                else -> {
                    r.addOption("-f", "ba/b"); r.addOption("-x")
                    r.addOption("--audio-format", listOf("mp3", "wav", "m4a")[m - 2]); r.addOption("--audio-quality", "0")
                }
            }
            if ((start.isNotEmpty() || end.isNotEmpty()) && m != 5) {
                r.addOption("--download-sections", "*" + start.ifEmpty { "0" } + "-" + end.ifEmpty { "inf" })
                r.addOption("--force-keyframes-at-cuts")
            }
            if (opts[0]) { r.addOption("--write-subs"); r.addOption("--write-auto-subs"); r.addOption("--sub-langs", "ar,en"); r.addOption("--convert-subs", "srt") }
            if (opts[1] || m == 5) { r.addOption("--write-thumbnail"); r.addOption("--convert-thumbnails", "jpg") }
            val tag = listOf("video", "mute", "audio", "audio", "audio", "thumb")[m] + " " + System.currentTimeMillis() / 1000
            r.addOption("-o", File(work, "%(title).60s $tag.%(ext)s").absolutePath)
            progress(0); say("ببدأ...")
            YoutubeDL.getInstance().execute(r, "beno") { p, eta, _ ->
                if (p >= 0) { progress(p.toInt()); say("بينزل... باقي $eta ثانية") }
            }
            val files = work.listFiles()?.filter { it.isFile && it.extension != "part" } ?: emptyList()
            if (files.isEmpty()) throw Exception("مفيش ملف نزل")
            say("بحفظ الملف...")
            files.forEach { save(it) }
            progress(100); say("✅ خلص. هتلاقيه في Download/Beno")
        }
    }

    private fun save(file: File) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/Beno")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw Exception("الحفظ فشل")
        contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        file.delete()
    }
}
