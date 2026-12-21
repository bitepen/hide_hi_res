package com.lighty.hidehires;

import android.graphics.Canvas;
import android.graphics.drawable.Drawable;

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
        XposedBridge.log("[HideHiRes] avtc 内部探针已加载！");

        XposedHelpers.findAndHookMethod(
                CELL_CLASS,
                lpparam.classLoader,
                "onDraw",
                Canvas.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        if (loggedDumps.size() >= 6) return;

                        Object cell = param.thisObject;
                        for (Field f : cell.getClass().getDeclaredFields()) {
                            try {
                                f.setAccessible(true);
                                Object val = f.get(cell);
                                // 动态匹配 size=-1x-1 的角标图层（即 avtc），不写死字段名
                                if (val instanceof Drawable && ((Drawable) val).getIntrinsicWidth() == -1) {
                                    String dump = dumpObject(val);
                                    if (loggedDumps.add(dump)) {
                                        XposedBridge.log("[HideHiRes] 角标图层 (" + val.getClass().getName() + "):" + dump);
                                    }
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
        );
    }

    private String dumpObject(Object obj) {
        StringBuilder sb = new StringBuilder();
        for (Field f : obj.getClass().getDeclaredFields()) {
            try {
                f.setAccessible(true);
                Object v = f.get(obj);
                if (v == null) continue;
                String desc;
                if (v instanceof Drawable) {
                    Drawable d = (Drawable) v;
                    desc = d.getClass().getSimpleName() + "(size=" + d.getIntrinsicWidth() + "x" + d.getIntrinsicHeight() + ", bounds=" + d.getBounds() + ")";
                } else {
                    desc = v.getClass().getSimpleName() + "=" + v;
                }
                sb.append("\n  - ").append(f.getName()).append(": ").append(desc);
            } catch (Throwable ignored) {
            }
        }
        return sb.toString();
    }
}