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

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TARGET_PKG = "com.google.android.apps.photos";
    private static final ThreadLocal<int[]> currentTile = new ThreadLocal<>();
    private static final Set<String> loggedDescs = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private static final AtomicInteger drawLogCount = new AtomicInteger(0);

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) return;
        XposedBridge.log("[HideHiRes] 模块已成功加载进 Google 相册！");

        // 1. 探测 View.draw 和无障碍描述
        XposedHelpers.findAndHookMethod(
                View.class,
                "draw",
                Canvas.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        View view = (View) param.thisObject;
                        CharSequence cs = view.getContentDescription();
                        if (cs == null) return;
                        String desc = cs.toString();

                        if (loggedDescs.size() < 15 && loggedDescs.add(desc)) {
                            XposedBridge.log("[HideHiRes] 发现 desc (" + view.getClass().getSimpleName()
                                    + ", " + view.getWidth() + "x" + view.getHeight() + "): " + desc);
                        }

                        String lower = desc.toLowerCase();
                        if (desc.contains("高分辨率") || lower.contains("high resolution") || lower.contains("hi-res")) {
                            param.setObjectExtra("hit", Boolean.TRUE);
                            param.setObjectExtra("prev", currentTile.get());
                            currentTile.set(new int[]{view.getWidth(), view.getHeight()});
                        }
                    }

                    @Override
                    protected void afterHookedMethod(MethodHookParam param) {
                        if (Boolean.TRUE.equals(param.getObjectExtra("hit"))) {
                            currentTile.set((int[]) param.getObjectExtra("prev"));
                        }
                    }
                }
        );

        // 2. 探测 Drawable.draw
        XC_MethodHook drawableHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                int[] tile = currentTile.get();
                if (tile == null) return;
                if (drawLogCount.incrementAndGet() <= 30) {
                    Drawable d = (Drawable) param.thisObject;
                    XposedBridge.log("[HideHiRes] Drawable=" + d.getClass().getSimpleName()
                            + ", bounds=" + d.getBounds() + ", tile=" + tile[0] + "x" + tile[1]);
                }
            }
        };
        XposedHelpers.findAndHookMethod(VectorDrawable.class, "draw", Canvas.class, drawableHook);
        XposedHelpers.findAndHookMethod(BitmapDrawable.class, "draw", Canvas.class, drawableHook);

        // 3. 探测 Canvas.drawBitmap
        XC_MethodHook bitmapHook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                int[] tile = currentTile.get();
                if (tile == null) return;
                if (!(param.args[0] instanceof Bitmap)) return;
                Bitmap bmp = (Bitmap) param.args[0];
                if (drawLogCount.incrementAndGet() <= 30) {
                    XposedBridge.log("[HideHiRes] Canvas.drawBitmap: bmp="
                            + bmp.getWidth() + "x" + bmp.getHeight() + ", tile=" + tile[0] + "x" + tile[1]);
                }
            }
        };
        XposedHelpers.findAndHookMethod(Canvas.class, "drawBitmap", Bitmap.class, float.class, float.class, Paint.class, bitmapHook);
        XposedHelpers.findAndHookMethod(Canvas.class, "drawBitmap", Bitmap.class, Rect.class, Rect.class, Paint.class, bitmapHook);
        XposedHelpers.findAndHookMethod(Canvas.class, "drawBitmap", Bitmap.class, Rect.class, RectF.class, Paint.class, bitmapHook);
    }
}