package dev.mirafit

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.media.ExifInterface
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Cutting the table out of a photo, before its text is read. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LabelReaderTest {
    /** A gray photo with a blue table of 400 by 200 in it, turned by [degrees] around 600, 1000. Its top left is red. */
    private fun photo(degrees: Float, orientation: Int = ExifInterface.ORIENTATION_NORMAL): ImageDecoder.Source {
        val sideways = orientation == ExifInterface.ORIENTATION_ROTATE_90
        val picture = if (sideways) Bitmap.createBitmap(1600, 1200, Bitmap.Config.ARGB_8888) else Bitmap.createBitmap(1200, 1600, Bitmap.Config.ARGB_8888)
        Canvas(picture).apply {
            drawColor(Color.GRAY)
            // The camera saves the picture as its sensor sees it, and says how to turn it.
            if (sideways) {
                translate(0f, 1200f)
                rotate(-90f)
            }
            rotate(degrees, 600f, 1000f)
            drawRect(400f, 900f, 800f, 1100f, Paint().apply { color = Color.BLUE })
            drawRect(400f, 900f, 500f, 950f, Paint().apply { color = Color.RED })
        }
        val file = File.createTempFile("photo", ".jpg")
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.JPEG, 95, it) }
        ExifInterface(file.path).apply {
            setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
            saveAttributes()
        }
        return ImageDecoder.createSource(file)
    }

    private fun check(source: ImageDecoder.Source, degrees: Double) {
        val whole = wholePhoto(source)
        assertEquals(1200 to 1600, whole.fullWidth to whole.fullHeight)
        val area = LabelArea(600.0, 1000.0, 440.0, 240.0, Math.toRadians(degrees), 20.0)
        val cut = closeUp(source, whole, area)
        // Lines of 20 become 40, so everything is twice as large.
        assertEquals(880 to 480, cut.width to cut.height)
        fun near(color: Int, x: Int, y: Int) =
            cut.getPixel(x, y).let {
                assertTrue(
                    "$x, $y at $degrees: " + Integer.toHexString(it),
                    listOf(Color.red(it) - Color.red(color), Color.green(it) - Color.green(color), Color.blue(it) - Color.blue(color)).all { d -> d in -40..40 },
                )
            }
        near(Color.BLUE, 440, 240)
        near(Color.RED, 60, 60)
        near(Color.BLUE, 820, 420)
        near(Color.GRAY, 15, 15)
        near(Color.GRAY, 865, 465)
    }

    @Test
    fun theTableIsCutOutUprightAndLarger() = check(photo(0f), 0.0)

    @Test
    fun aTiltedTableIsStraightened() = listOf(15.0, -30.0, 90.0).forEach { check(photo(it.toFloat()), it) }

    @Test
    fun aPhotoThatIsSavedSidewaysIsCutAtTheSamePlace() = check(photo(10f, ExifInterface.ORIENTATION_ROTATE_90), 10.0)

    @Test
    fun aTableAtTheEdgeOfThePhotoIsCutToo() {
        val source = photo(0f)
        val cut = closeUp(source, wholePhoto(source), LabelArea(1150.0, 1580.0, 300.0, 200.0, 0.0, 40.0))
        assertEquals(300 to 200, cut.width to cut.height)
        assertEquals("Nothing is there", Color.WHITE, cut.getPixel(290, 190))
    }
}
