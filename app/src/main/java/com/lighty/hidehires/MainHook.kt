package com.lighty.hidehires

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.VectorDrawable
import android.view.View
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import de.robv.android.xposed.callbacks.XC_LoadPackage

class MainHook : IXposedHookLoadPackage {

    companion object {
        private const val TARGET_PKG = "com.google.android.apps.photos"
        // 如果装完没生效，把这里改成 true，重开相册后在 LSPosed 日志里看具体走了哪个绘制方法
        private const val DEBUG = false

        // 记录当前正在绘制的高分辨率缩略图尺寸 (宽, 高)
        private val currentHighResTile = ThreadLocal<Pair<Int, Int>?>()
        private val matrixValues = ThreadLocal.withInitial { FloatArray(9) }
    }

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName != TARGET_PKG) return

        // 1. 监听 View.draw，通过无障碍标签识别“高分辨率”缩略图
        XposedHelpers.findAndHookMethod(
            View::class.java,
            "draw",
            Canvas::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as View
                    val desc = view.contentDescription?.toString() ?: return

                    if (desc.contains("高分辨率") || desc.contains("High resolution", ignoreCase = true)) {
                        // 保存上一层状态，防止嵌套 View 互相覆盖
                        param.setObjectExtra("prev_tile", currentHighResTile.get())
                        currentHighResTile.set(Pair(view.width, view.height))
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    if (param.getObjectExtra("prev_tile") != null || currentHighResTile.get() != null) {
                        val view = param.thisObject as View
                        val desc = view.contentDescription?.toString() ?: return
                        if (desc.contains("高分辨率") || desc.contains("High resolution", ignoreCase = true)) {
                            @Suppress("UNCHECKED_CAST")
                            currentHighResTile.set(param.getObjectExtra("prev_tile") as? Pair<Int, Int>)
                        }
                    }
                }
            }
        )

        // 2. 拦截右上角角标的绘制（覆盖矢量图与位图两种 Drawable）
        val drawableDrawHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val tileSize = currentHighResTile.get() ?: return
                val (tileW, tileH) = tileSize
                if (tileW <= 0 || tileH <= 0) return

                val drawable = param.thisObject as Drawable
                val canvas = param.args[0] as Canvas
                val bounds = drawable.bounds

                val w = bounds.width()
                val h = bounds.height()

                // 排除铺满整张缩略图的照片本体，只关注面积较小的小图标
                if (w <= 0 || h <= 0 || w > tileW / 2 || h > tileH / 2) return

                // 兼容两种常见画法：直接用 bounds 定位，或先 canvas.translate 再画在 (0,0)
                @Suppress("DEPRECATION")
                val matrix: Matrix = canvas.matrix
                val values = matrixValues.get()!!
                matrix.getValues(values)
                val effectiveLeft = bounds.left + values[Matrix.MTRANS_X]
                val effectiveTop = bounds.top + values[Matrix.MTRANS_Y]

                if (DEBUG) {
                    XposedBridge.log(
                        "[HideHiRes] ${drawable.javaClass.simpleName} " +
                            "tile=${tileW}x${tileH}, size=${w}x${h}, " +
                            "bounds=$bounds, pos=(${effectiveLeft.toInt()}, ${effectiveTop.toInt()})"
                    )
                }

                // 判定是否在右上角区域（靠右半边 + 靠上半边，或通过 translate 平移到右上角）
                val isTopRightByBounds = bounds.left > tileW * 0.4f && bounds.top < tileH * 0.4f
                val isSmallIconTranslated = bounds.left == 0 && bounds.top == 0 && w < tileW * 0.35f && h < tileH * 0.35f

                if (isTopRightByBounds || isSmallIconTranslated) {
                    // 直接跳过这次绘制，不修改任何原图或状态
                    param.result = null
                }
            }
        }

        XposedHelpers.findAndHookMethod(VectorDrawable::class.java, "draw", Canvas::class.java, drawableDrawHook)
        XposedHelpers.findAndHookMethod(BitmapDrawable::class.java, "draw", Canvas::class.java, drawableDrawHook)
    }
}