package com.lighty.hidehires;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.text.TextPaint;
import android.view.View;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TARGET_PKG = "com.google.android.apps.photos";
    private static final String CAMERA_PKG = "com.google.android.GoogleCamera";
    private static final String CELL_CLASS = "com.google.android.apps.photos.photoadapteritem.PhotoCellView";
    private static final String ICON_PREFIX = "SpecialTypesProvider/icon/";
    private static final String ICON_SUFFIX = "/badge";

    // 缓存反射字段
    private static Field overlayDrawableField;
    private static Field badgeHolderField;
    private static Field badgePaintField;
    private static Field badgeRequestField;

    // 仅在主线程 onDraw 中访问，无需同步开销
    private static final Map<Object, Boolean> requestCache = new WeakHashMap<>();
    private static final Map<String, Boolean> hideIdCache = new HashMap<>();
    private static Resources cameraRes;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) return;

        // 预置当前已确认的 HI RES 图标 ID
        hideIdCache.put("2131231504", Boolean.TRUE);

        XposedHelpers.findAndHookMethod(
                CELL_CLASS,
                lpparam.classLoader,
                "onDraw",
                Canvas.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            View cell = (View) param.thisObject;
                            Object overlay = getOverlayDrawable(cell);
                            if (overlay == null) return;

                            Object badgeHolder = getBadgeHolder(overlay);
                            if (badgeHolder == null) return;

                            Paint paint = (Paint) badgePaintField.get(badgeHolder);
                            if (paint == null) return;

                            Object request = badgeRequestField.get(badgeHolder);
                            boolean hide = false;

                            if (request != null) {
                                Boolean cached = requestCache.get(request);
                                if (cached != null) {
                                    hide = cached;
                                } else {
                                    hide = resolveShouldHide(cell.getContext(), request);
                                    requestCache.put(request, hide);
                                }
                            }

                            int targetAlpha = hide ? 0 : 255;
                            if (paint.getAlpha() != targetAlpha) {
                                paint.setAlpha(targetAlpha);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
        );
    }

    private boolean resolveShouldHide(Context context, Object request) {
        String reqStr = request.toString();
        int start = reqStr.indexOf(ICON_PREFIX);
        if (start == -1) return false;

        start += ICON_PREFIX.length();
        int end = reqStr.indexOf(ICON_SUFFIX, start);
        if (end == -1) return false;

        String iconId = reqStr.substring(start, end);
        Boolean cachedId = hideIdCache.get(iconId);
        if (cachedId != null) return cachedId;

        boolean hide = false;
        try {
            if (cameraRes == null) {
                cameraRes = context.getPackageManager().getResourcesForApplication(CAMERA_PKG);
            }
            String entryName = cameraRes.getResourceEntryName(Integer.parseInt(iconId));
            String lower = entryName.toLowerCase();
            if (lower.contains("hires") || lower.contains("high_res") || lower.contains("50mp")) {
                hide = true;
            }
            XposedBridge.log("[HideHiRes] 识别新角标: id=" + iconId + ", name=" + entryName + ", hide=" + hide);
        } catch (Throwable ignored) {
        }
        hideIdCache.put(iconId, hide);
        return hide;
    }

    private Object getOverlayDrawable(View cell) throws Exception {
        if (overlayDrawableField != null) {
            return overlayDrawableField.get(cell);
        }
        for (Field f : cell.getClass().getDeclaredFields()) {
            f.setAccessible(true);
            Object val = f.get(cell);
            if (val instanceof Drawable && ((Drawable) val).getIntrinsicWidth() == -1) {
                overlayDrawableField = f;
                return val;
            }
        }
        return null;
    }

    private Object getBadgeHolder(Object overlay) throws Exception {
        if (badgeHolderField != null) {
            return badgeHolderField.get(overlay);
        }
        for (Field f : overlay.getClass().getDeclaredFields()) {
            f.setAccessible(true);
            Object child = f.get(overlay);
            if (child == null) continue;
            String clsName = child.getClass().getName();
            if (clsName.startsWith("java.") || clsName.startsWith("android.")) continue;

            Field foundPaint = null;
            Field foundReq = null;
            for (Field cf : child.getClass().getDeclaredFields()) {
                cf.setAccessible(true);
                Object cv = cf.get(child);
                if (cv instanceof Paint && !(cv instanceof TextPaint)) {
                    foundPaint = cf;
                } else if (cv != null && cv.toString().contains(ICON_PREFIX)) {
                    foundReq = cf;
                }
            }
            if (foundPaint != null && foundReq != null) {
                badgePaintField = foundPaint;
                badgeRequestField = foundReq;
                badgeHolderField = f;
                return child;
            }
        }
        return null;
    }
}