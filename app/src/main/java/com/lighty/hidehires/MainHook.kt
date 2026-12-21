package com.lighty.hidehires

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.VectorDrawable
import android.view.View
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

class MainHook : IXposedHookLoadPackage {

    companion object {
        private const val TARGET_PKG = "com.google.android.apps.photos"
        private val currentTile = ThreadLocal<Pair<Int, Int>?>()
        private val loggedDescs = ConcurrentHashMap.newKeySet<String>()
        private val drawLogCount = AtomicInteger(0)
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PKG) return
        XposedBridge.log("[HideHiRes] 模块已成功加载进 Google 相册！")

        // 1. 探测 View.draw 和 contentDescription
        XposedHelpers.findAndHookMethod(
            View::class.java,
            "draw",
            Canvas::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as View
                    val desc = view.contentDescription?.toString() ?: return

                    // 采样打印前 15 条不同的无障碍描述，确认“高分辨率”到底长什么样
                    if (loggedDescs.size < 15 && loggedDescs.add(desc)) {
                        XposedBridge.log("[HideHiRes] 发现 desc (${view.javaClass.simpleName}, ${view.width}x${view.height}): $desc")
                    }

                    if (desc.contains("高分辨率") || desc.contains("High resolution", ignoreCase = true) || desc.contains("Hi-Res", ignoreCase = true)) {
                        param.setObjectExtra("hit", true)
                        param.setObjectExtra("prev", currentTile.get())
                        currentTile.set(Pair(view.width, view.height))
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.getObjectExtra("hit") == true) {
                        @Suppress("UNCHECKED_CAST")
                        currentTile.set(param.getObjectExtra("prev") as? Pair<Int, Int>)
                    }
                }
            }
        )

        // 2. 探测 Drawable.draw
        val drawableHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val tile = currentTile.get() ?: return
                if (drawLogCount.incrementAndGet() <= 30) {
                    val d = param.thisObject as Drawable
                    XposedBridge.log("[HideHiRes] Drawable=${d.javaClass.simpleName}, bounds=${d.bounds}, tile=${tile.first}x${tile.second}")
                }
            }
        }
        XposedHelpers.findAndHookMethod(VectorDrawable::class.java, "draw", Canvas::class.java, drawableHook)
        XposedHelpers.findAndHookMethod(BitmapDrawable::class.java, "draw", Canvas::class.java, drawableHook)

        // 3. 探测 Canvas.drawBitmap（常见重载）
        val bitmapHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val tile = currentTile.get() ?: return
                val bmp = param.args[0] as? Bitmap ?: return
                if (drawLogCount.incrementAndGet() <= 30) {
                    XposedBridge.log("[HideHiRes] Canvas.drawBitmap: bmp=${bmp.width}x${bmp.height}, tile=${tile.first}x${tile.second}")
                }
            }
        }
        XposedHelpers.findAndHookMethod(Canvas::class.java, "drawBitmap", Bitmap::class.java, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType, Paint::class.java, bitmapHook)
        XposedHelpers.findAndHookMethod(Canvas::class.java, "drawBitmap", Bitmap::class.java, Rect::class.java, Rect::class.java, Paint::class.java, bitmapHook)
        XposedHelpers.findAndHookMethod(Canvas::class.java, "drawBitmap", Bitmap::class.java, Rect::class.java, RectF::class.java, Paint::class.java, bitmapHook)
    }
}