package com.lighty.hidehires;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicInteger;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TARGET_PKG = "com.google.android.apps.photos";
    private static final String CELL_CLASS = "com.google.android.apps.photos.photoadapteritem.PhotoCellView";
    private static final AtomicInteger dumpCount = new AtomicInteger(0);

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) return;
        XposedBridge.log("[HideHiRes] PhotoCellView 反射探针已加载！");

        XposedHelpers.findAndHookMethod(
                CELL_CLASS,
                lpparam.classLoader,
                "onDraw",
                Canvas.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        // 只采样前 5 个带角标候选的缩略图，避免刷屏
                        if (dumpCount.get() >= 5) return;

                        Object cell = param.thisObject;
                        StringBuilder sb = new StringBuilder();
                        boolean foundSmallDrawable = false;

                        for (Field f : cell.getClass().getDeclaredFields()) {
                            try {
                                f.setAccessible(true);
                                Object val = f.get(cell);
                                if (val instanceof Drawable) {
                                    Drawable d = (Drawable) val;
                                    sb.append("\n  - 字段 ").append(f.getName())
                                            .append(" = ").append(d.getClass().getName())
                                            .append(" | bounds=").append(d.getBounds())
                                            .append(" | size=").append(d.getIntrinsicWidth())
                                            .append("x").append(d.getIntrinsicHeight());
                                    if (d.getIntrinsicWidth() > 0 && d.getIntrinsicWidth() < 150) {
                                        foundSmallDrawable = true;
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }

                        if (foundSmallDrawable && dumpCount.incrementAndGet() <= 5) {
                            XposedBridge.log("[HideHiRes] PhotoCellView 内部 Drawable:" + sb);
                        }
                    }
                }
        );
    }
}