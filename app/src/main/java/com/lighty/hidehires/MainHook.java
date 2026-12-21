package com.lighty.hidehires;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.reflect.Field;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TARGET_PKG = "com.google.android.apps.photos";
    private static final String CELL_CLASS = "com.google.android.apps.photos.photoadapteritem.PhotoCellView";
    private static final Set<String> loggedDumps = Collections.newSetFromMap(new ConcurrentHashMap<>());

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) return;
        XposedBridge.log("[HideHiRes] avtb 展开探针已加载！");

        XposedHelpers.findAndHookMethod(
                CELL_CLASS,
                lpparam.classLoader,
                "onDraw",
                Canvas.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (loggedDumps.size() >= 8) return;

                        View view = (View) param.thisObject;
                        Resources res = view.getResources();

                        for (Field f : view.getClass().getDeclaredFields()) {
                            try {
                                f.setAccessible(true);
                                Object val = f.get(view);
                                // 定位到 avtc
                                if (val instanceof Drawable && ((Drawable) val).getIntrinsicWidth() == -1) {
                                    String dump = dumpChildren(val, res);
                                    if (!dump.isEmpty() && loggedDumps.add(dump)) {
                                        XposedBridge.log("[HideHiRes] avtc 子对象内容:" + dump);
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
        );
    }

    private String dumpChildren(Object avtc, Resources res) {
        StringBuilder sb = new StringBuilder();
        for (Field f : avtc.getClass().getDeclaredFields()) {
            try {
                f.setAccessible(true);
                Object child = f.get(avtc);
                if (child == null) continue;
                String clsName = child.getClass().getName();
                // 跳过基础类型和系统类，只展开像 avtb 这样的内部对象
                if (clsName.startsWith("java.") || clsName.startsWith("android.")) continue;

                String inner = dumpFields(child, res);
                if (!inner.isEmpty()) {
                    sb.append("\n  [").append(f.getName()).append(" (").append(child.getClass().getSimpleName()).append(")]").append(inner);
                }
            } catch (Throwable ignored) {
            }
        }
        return sb.toString();
    }

    private String dumpFields(Object obj, Resources res) {
        StringBuilder sb = new StringBuilder();
        for (Field f : obj.getClass().getDeclaredFields()) {
            try {
                f.setAccessible(true);
                Object v = f.get(obj);
                if (v == null) continue;

                String desc;
                if (v instanceof Integer) {
                    int num = (Integer) v;
                    if (num == 0) continue;
                    desc = String.valueOf(num);
                    // 如果像资源 ID，自动翻译成资源名
                    if (num > 0x7f000000) {
                        try {
                            desc += " (res=" + res.getResourceEntryName(num) + ")";
                        } catch (Throwable ignored) {
                        }
                    }
                } else if (v instanceof Boolean) {
                    if (!(Boolean) v) continue;
                    desc = "true";
                } else if (v instanceof Drawable) {
                    Drawable d = (Drawable) v;
                    desc = d.getClass().getSimpleName() + "(" + d.getIntrinsicWidth() + "x" + d.getIntrinsicHeight() + ", " + d.getBounds() + ")";
                } else if (v instanceof Bitmap) {
                    Bitmap b = (Bitmap) v;
                    desc = "Bitmap(" + b.getWidth() + "x" + b.getHeight() + ")";
                } else if (v instanceof Enum) {
                    desc = "Enum:" + ((Enum<?>) v).name();
                } else {
                    desc = v.getClass().getSimpleName() + "=" + v;
                }
                sb.append("\n    - ").append(f.getName()).append(": ").append(desc);
            } catch (Throwable ignored) {
            }
        }
        return sb.toString();
    }
}