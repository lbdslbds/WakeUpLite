package dev.local.wakeuplite;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.Paint;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.WeakHashMap;

/** Local display options for the main window. No changes to the host's theme or tab model. */
final class LocalDisplay implements Application.ActivityLifecycleCallbacks {
    private static final String NIGHT = "night", MINIMAL = "minimal";
    private static final int ICONS = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
    // UI thread only. Values must not keep a window alive.
    private static final WeakHashMap<View, State> WINDOWS = new WeakHashMap<>();
    private final String mainActivity;

    LocalDisplay(String mainActivity) {
        this.mainActivity = mainActivity;
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("dev.local.wakeuplite.display", Context.MODE_PRIVATE);
    }

    static void addControls(LinearLayout anchor) {
        if (anchor == null || anchor.getVisibility() != View.GONE
                || !(anchor.getParent() instanceof LinearLayout list)
                || list.getOrientation() != LinearLayout.VERTICAL) return;
        int index = list.indexOfChild(anchor);
        if (index < 0 || (index > 0 && list.getChildAt(index - 1) instanceof Controls)) return;
        list.addView(new Controls(list.getContext()), index);
    }

    private static final class Controls extends LinearLayout {
        Controls(Context context) {
            super(context);
            setOrientation(VERTICAL);
            addSwitch(NIGHT, "本地夜间模式");
            addSwitch(MINIMAL, "本地极简模式");
        }

        private void addSwitch(String key, String label) {
            Context context = getContext();
            SharedPreferences prefs = preferences(context);
            Switch toggle = new Switch(context);
            float dp = getResources().getDisplayMetrics().density;
            int inset = Math.round(16 * dp);
            toggle.setPaddingRelative(inset, 0, inset, 0);
            toggle.setMinHeight(Math.round(52 * dp));
            toggle.setText(label);
            toggle.setChecked(prefs.getBoolean(key, false));
            toggle.setOnCheckedChangeListener((button, enabled) -> {
                prefs.edit().putBoolean(key, enabled).apply();
                refresh(button.getRootView());
            });
            addView(toggle, LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        }
    }

    @Override public void onActivityResumed(Activity activity) {
        if (!mainActivity.equals(activity.getClass().getName())) return;
        View decor = activity.getWindow().getDecorView();
        WINDOWS.computeIfAbsent(decor, unused -> new State());
        decor.post(() -> refresh(decor));
    }

    private static void refresh(View decor) {
        State state = WINDOWS.get(decor);
        if (state == null || !decor.isAttachedToWindow()) return;
        try {
            SharedPreferences prefs = preferences(decor.getContext());
            WindowInsetsController bars = decor.getWindowInsetsController();
            if (bars == null) return;
            state.night(decor, bars, prefs.getBoolean(NIGHT, false));
            state.minimal(decor, bars, prefs.getBoolean(MINIMAL, false));
        } catch (RuntimeException e) {
            Log.w(Rules.TAG, "跳过本地显示调整 (" + e.getClass().getSimpleName() + ")");
        }
    }

    private static final class State {
        boolean filtered, immersive;
        int oldIcons, oldBehavior, visibleBars;
        WeakReference<View> calendar;

        void night(View decor, WindowInsetsController bars, boolean enabled) {
            if (!enabled && !filtered) return;
            TypedValue light = new TypedValue();
            boolean lightTheme = decor.getContext().getTheme().resolveAttribute(
                    android.R.attr.isLightTheme, light, true) ? light.data != 0
                    : !decor.getResources().getConfiguration().isNightModeActive();
            if (enabled && lightTheme) {
                if (filtered || !decor.isHardwareAccelerated() || decor.getLayerType() != View.LAYER_TYPE_NONE) return;
                Paint paint = new Paint();
                paint.setColorFilter(new ColorMatrixColorFilter(nightMatrix()));
                oldIcons = bars.getSystemBarsAppearance() & ICONS;
                decor.setLayerType(View.LAYER_TYPE_HARDWARE, paint);
                filtered = true;
                bars.setSystemBarsAppearance(0, ICONS);
            } else if (filtered) {
                if (decor.getLayerType() == View.LAYER_TYPE_HARDWARE) {
                    decor.setLayerType(View.LAYER_TYPE_NONE, null);
                }
                bars.setSystemBarsAppearance(oldIcons, ICONS);
                filtered = false;
            }
        }

        void minimal(View decor, WindowInsetsController bars, boolean enabled) {
            if (!enabled && !immersive) return;
            int status = WindowInsets.Type.statusBars(), nav = WindowInsets.Type.navigationBars();
            if (enabled) {
                if (!immersive) {
                    WindowInsets insets = decor.getRootWindowInsets();
                    if (insets == null) return;
                    visibleBars = (insets.isVisible(status) ? status : 0) | (insets.isVisible(nav) ? nav : 0);
                    oldBehavior = bars.getSystemBarsBehavior();
                    immersive = true;
                }
                bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                bars.hide(status | nav);
                View tab = calendar == null ? null : calendar.get();
                if (tab == null || !tab.isAttachedToWindow()) {
                    tab = calendarTab(decor);
                    if (tab != null) {
                        calendar = new WeakReference<>(tab);
                        tab.setVisibility(View.GONE);
                    }
                }
            } else {
                View tab = calendar == null ? null : calendar.get();
                if (tab != null && tab.getVisibility() == View.GONE) tab.setVisibility(View.VISIBLE);
                calendar = null;
                bars.setSystemBarsBehavior(oldBehavior);
                if (visibleBars != 0) bars.show(visibleBars);
                immersive = false;
            }
        }
    }

    // Reverse neutral brightness while retaining RGB differences, with softer whites.
    static float[] nightMatrix() {
        return new float[]{
                .18f, -.50f, -.50f, 0, 230,
                -.50f, .18f, -.50f, 0, 231,
                -.50f, -.50f, .18f, 0, 236,
                0, 0, 0, 1, 0
        };
    }

    // Require a compact bottom strip and the entire tab sequence. Never remove a page.
    private static View calendarTab(View decor) {
        ArrayList<View> matches = new ArrayList<>();
        decor.findViewsWithText(matches, "日程", View.FIND_VIEWS_WITH_TEXT | View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        for (View match : matches) {
            for (View v = match; v.getParent() instanceof ViewGroup group; v = group) {
                if (group.getChildCount() != 3 || group.getChildAt(0) != v || !v.isShown()
                        || group.getWidth() < decor.getWidth() * .7f || group.getHeight() == 0
                        || group.getHeight() > 112 * decor.getResources().getDisplayMetrics().density) continue;
                int[] pos = new int[2];
                group.getLocationInWindow(pos);
                if (pos[1] > decor.getHeight() * .65f && labelled(v, "日程")
                        && labelled(group.getChildAt(1), "课表") && labelled(group.getChildAt(2), "我的")) return v;
            }
        }
        return null;
    }

    private static boolean labelled(View view, String label) {
        CharSequence description = view.getContentDescription();
        if ((description != null && label.contentEquals(description))
                || (view instanceof TextView text && label.contentEquals(text.getText()))) return true;
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) {
                if (labelled(group.getChildAt(i), label)) return true;
            }
        }
        return false;
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) {}
    @Override public void onActivityStarted(Activity activity) {}
    @Override public void onActivityPaused(Activity activity) {}
    @Override public void onActivityStopped(Activity activity) {}
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
    @Override public void onActivityDestroyed(Activity activity) {}
}
