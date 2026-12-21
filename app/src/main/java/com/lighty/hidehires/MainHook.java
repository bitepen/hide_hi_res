package com.lighty.hidehires;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final String TARGET_PKG = "com.google.android.apps.photos";
    private static final String CAMERA_PKG = "com.google.android.GoogleCamera";
    private static final String CELL_CLASS = "com.google.android.apps.photos.photoadapteritem.PhotoCellView";
    private static final Pattern ICON_ID_PATTERN = Pattern.compile("SpecialTypesProvider/icon/(\\d+)/badge");

    // 缓存反射字段，保证高速滑动零卡顿
    private static volatile Field overlayDrawableField;
    private static volatile Field badgeHolderField;
    private static volatile Field badgePaintField;
    private static volatile Field badgeRequestField;

    // 缓存每个图标 ID 是否需要隐藏
    private static final Map<String, Boolean> hideIdCache = new ConcurrentHashMap<>();
    private static Resources cameraRes;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) {
        if (!TARGET_PKG.equals(lpparam.packageName)) return;
        XposedBridge.log("[HideHiRes] 正式版已加载！");

        // 预置当前确认的 HI RES 图标 ID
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
                            Object request = badgeRequestField.get(badgeHolder);
                            if (paint == null || request == null) return;

                            String reqStr = request.toString();
                            Matcher m = ICON_ID_PATTERN.matcher(reqStr);
                            if (m.find()) {
                                String iconId = m.group(1);
                                if (shouldHide(cell.getContext(), iconId)) {
                                    paint.setAlpha(0);
                                } else {
                                    paint.setAlpha(255);
                                }
                            } else {
                                paint.setAlpha(255);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
        );
    }

    private boolean shouldHide(Context context, String iconId) {
        Boolean cached = hideIdCache.get(iconId);
        if (cached != null) return cached;

        boolean hide = false;
        try {
            if (cameraRes == null) {
                cameraRes = context.getPackageManager().getResourcesForApplication(CAMERA_PKG);
            }
            String entryName = cameraRes.getResourceEntryName(Integer.parseInt(iconId));
            XposedBridge.log("[HideHiRes] 发现相机角标: id=" + iconId + ", name=" + entryName);
            String lower = entryName.toLowerCase();
            // 兼容未来 Pixel 相机更新后 ID 变动的情况
            if (lower.contains("hires") || lower.contains("high_res") || lower.contains("50mp")) {
                hide = true;
            }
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
                if (cv instanceof Paint && !(cv instanceof android.text.TextPaint)) {
                    foundPaint = cf;
                } else if (cv != null && cv.toString().contains("SpecialTypesProvider/icon/")) {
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