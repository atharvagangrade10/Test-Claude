package com.shloka.reminder

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.test.core.app.ActivityScenario
import java.io.File
import org.robolectric.Shadows.shadowOf

fun <A : Activity> ActivityScenario<A>.shot(name: String) {
    shadowOf(Looper.getMainLooper()).idle()
    onActivity {
        val view = it.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File("build/screenshots").apply { mkdirs() }.resolve("$name.png").outputStream()
            .use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
    }
}

/** Robolectric gives each test a new phone, so the app's singletons have to go with the old one. */
fun forgetSingletons() = listOf(Store::class.java, Sync::class.java).forEach {
    it.getDeclaredField("instance").apply { isAccessible = true }.set(null, null)
}
