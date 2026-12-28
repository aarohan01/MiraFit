package dev.mirafit

import android.app.Activity
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.Executors
import org.json.JSONArray
import org.json.JSONObject

/** TESTING ONLY, never on main: reads every photo in files/bench and writes down what was seen. */
class LabelBench : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val dir = File(filesDir, "bench")
        val pool = Executors.newFixedThreadPool(2)
        dir.listFiles()!!.filter { it.extension == "jpg" }.sorted().forEach { f -> pool.execute { one(f) } }
        pool.shutdown()
        Thread { pool.awaitTermination(1, java.util.concurrent.TimeUnit.HOURS); File(dir, "done").writeText("1") }.start()
    }

    private fun json(p: List<LabelPiece>) =
        JSONArray(p.map { JSONArray(listOf(it.text) + listOf(it.x, it.y, it.width, it.height, it.angle).map { v -> Math.round(v * 1000) / 1000.0 }) })

    private fun one(f: File) {
        val out = JSONObject()
        try {
            val client = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            val source = ImageDecoder.createSource(contentResolver, Uri.fromFile(f))
            var t = System.nanoTime()
            fun lap(name: String) { out.put(name, (System.nanoTime() - t) / 1_000_000); t = System.nanoTime() }
            val photo = wholePhoto(source)
            val first = client.read(photo.bitmap).pieces()
            lap("ms")
            out.put("size", "${photo.fullWidth}x${photo.fullHeight}").put("whole", json(first))
            labelArea(first)?.let { area ->
                out.put("area", area.toString())
                for (line in listOf(28.0, 40.0, 60.0)) {
                    t = System.nanoTime()
                    val cut = closeUp(source, photo, area, line)
                    out.put("close$line", json(client.read(cut).pieces()))
                    lap("ms$line")
                }
            }
            t = System.nanoTime()
            out.put("used", readLabel(this, Uri.fromFile(f)))
            lap("msUsed")
        } catch (e: Throwable) {
            out.put("error", e.toString())
        }
        File(f.path + ".json").writeText(out.toString())
    }
}
