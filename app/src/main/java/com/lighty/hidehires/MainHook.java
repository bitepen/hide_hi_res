package com.lighty.hidehires;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.VectorDrawable;
import android.view.View;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TARGET_PKG = "com.google.android.apps.photos";
    private static final ThreadLocal<int[]> currentTile = new ThreadLocal<>();
    private static final AtomicBoolean loggedClass = new AtomicBoolean(false);
    private static final AtomicInteger drawLogCount = new AtomicInteger(0);

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) return;
        XposedBridge.log("[HideHiRes] 定向探针已加载！");

        // 1. 直接盯住 PhotoCellView
        XposedHelpers.findAndHookMethod(
                View.class,
                "draw",
                Canvas.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        View view = (View) param.thisObject;
                        if (!"PhotoCellView".equals(view.getClass().getSimpleName())) return;

                        if (loggedClass.compareAndSet(false, true)) {
                            XposedBridge.log("[HideHiRes] 找到完整类名: " + view.getClass().getName());
                        }
                        param.setObjectExtra("is_cell", Boolean.TRUE);
                        param.setObjectExtra("prev", currentTile.get());
                        currentTile.set(new int[]{view.getWidth(), view.getHeight()});
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra("is_cell"))) {
                            currentTile.set((int[]) param.getObjectExtra("prev"));
                        }
                    }
                }
        );

        // 2. 抓取 PhotoCellView 内部所有的 Drawable 绘制
        XC_MethodHook drawableHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                int[] tile = currentTile.get();
                if (tile == null) return;
                Drawable d = (Drawable) param.thisObject;
                Rect b = d.getBounds();
                // 过滤掉铺满整格的照片本体，只记录小图标
                if (b.width() > tile[0] / 2 && b.height() > tile[1] / 2) return;

                if (drawLogCount.incrementAndGet() <= 30) {
                    XposedBridge.log("[HideHiRes] Drawable=" + d.getClass().getSimpleName()
                            + ", bounds=" + b
                            + ", intrinsic=" + d.getIntrinsicWidth() + "x" + d.getIntrinsicHeight()
                            + ", tile=" + tile[0] + "x" + tile[1]);
                }
            }
        };
        XposedHelpers.findAndHookMethod(VectorDrawable.class, "draw", Canvas.class, drawableHook);
        XposedHelpers.findAndHookMethod(BitmapDrawable.class, "draw", Canvas.class, drawableHook);

        // 3. 抓取 PhotoCellView 内部所有的 Canvas.drawBitmap 绘制
        XC_MethodHook bitmapHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                int[] tile = currentTile.get();
                if (tile == null) return;
                if (!(param.args[0] instanceof Bitmap)) return;
                Bitmap bmp = (Bitmap) param.args[0];
                if (bmp.getWidth() > tile[0] / 2 && bmp.getHeight() > tile[1] / 2) return;

                if (drawLogCount.incrementAndGet() <= 30) {
                    XposedBridge.log("[HideHiRes] Canvas.drawBitmap: bmp="
                            + bmp.getWidth() + "x" + bmp.getHeight()
                            + ", tile=" + tile[0] + "x" + tile[1]);
                }
            }
        };
        XposedHelpers.findAndHookMethod(Canvas.class, "drawBitmap", Bitmap.class, float.class, float.class, Paint.class, bitmapHook);
        XposedHelpers.findAndHookMethod(Canvas.class, "drawBitmap", Bitmap.class, Rect.class, Rect.class, Paint.class, bitmapHook);
        XposedHelpers.findAndHookMethod(Canvas.class, "drawBitmap", Bitmap.class, Rect.class, RectF.class, Paint.class, bitmapHook);
    }
}