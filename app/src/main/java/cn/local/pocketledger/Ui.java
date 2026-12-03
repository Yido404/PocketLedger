package cn.local.pocketledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

final class Ui {
    static final Interpolator EASE_OUT = new PathInterpolator(0.2f, 0f, 0f, 1f);
    static final Interpolator EASE_IN = new PathInterpolator(0.3f, 0f, 0.8f, 0.15f);
    static final Interpolator EASE_SPRING = new PathInterpolator(0.22f, 1.12f, 0.36f, 1f);

    static boolean isDark(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    static int back(Context c) { return isDark(c) ? 0xff101513 : 0xfff5f6f0; }
    static int paper(Context c) { return isDark(c) ? 0xff18201d : 0xffffffff; }
    static int ink(Context c) { return isDark(c) ? 0xffeaf2ed : 0xff172921; }
    static int muted(Context c) { return isDark(c) ? 0xff9ba9a1 : 0xff5e6d65; }
    static int mutedLight(Context c) { return isDark(c) ? 0xff6e7d75 : 0xff89968e; }
    static int green(Context c) { return isDark(c) ? 0xff2e7d63 : 0xff275749; }
    static int greenLight(Context c) { return isDark(c) ? 0xff245546 : 0xff316a59; }
    static int greenDark(Context c) { return isDark(c) ? 0xff16362c : 0xff1c4237; }
    static int accentText(Context c) { return isDark(c) ? 0xff67c99e : 0xff275749; }
    static int onPrimary(Context c) { return isDark(c) ? 0xfff4faf6 : 0xffffffff; }
    static int soft(Context c) { return isDark(c) ? 0xff21302a : 0xffe8f0e7; }
    static int line(Context c) { return isDark(c) ? 0xff25302b : 0xffe6ebe2; }
    static int fieldBg(Context c) { return isDark(c) ? 0xff121815 : 0xfff3f5ef; }
    static int warnBg(Context c) { return isDark(c) ? 0xff2b2214 : 0xfffff6e8; }
    static int warnBorder(Context c) { return isDark(c) ? 0xff4a371a : 0xfff0dbb8; }
    static int warnInk(Context c) { return isDark(c) ? 0xfff3b765 : 0xff8b5312; }
    static int statusOnBg(Context c) { return isDark(c) ? 0xff193228 : 0xffe5f2ec; }
    static int statusOnInk(Context c) { return isDark(c) ? 0xff6ad2a4 : 0xff1d5c46; }
    static int errorInk(Context c) { return isDark(c) ? 0xffff7b72 : 0xffc63d2f; }
    static int rippleColor(Context c) { return isDark(c) ? 0x2e67c99e : 0x22275749; }

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static float dpF(Context context, float value) {
        return value * context.getResources().getDisplayMetrics().density;
    }

    static GradientDrawable bg(Context context, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        return shape;
    }

    static GradientDrawable outlinedBg(Context context, int fillColor, int strokeColor, int strokeDp, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(fillColor);
        shape.setCornerRadius(dp(context, radius));
        if (strokeDp > 0 && strokeColor != Color.TRANSPARENT) {
            shape.setStroke(Math.max(1, dp(context, strokeDp)), strokeColor);
        }
        return shape;
    }

    static GradientDrawable gradientBg(Context context, int startColor, int endColor, int strokeColor, int radius) {
        GradientDrawable shape = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{startColor, endColor});
        shape.setCornerRadius(dp(context, radius));
        if (strokeColor != Color.TRANSPARENT) {
            shape.setStroke(Math.max(1, dp(context, 1)), strokeColor);
        }
        return shape;
    }

    static Drawable ripple(Context context, Drawable content, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor(context)), content, bg(context, 0xffffffff, radius));
    }

    static LinearLayout column(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    static LinearLayout row(Context context) {
        LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    static TextView text(Context context, String value, float size, int color, boolean bold) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        if (bold) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    static TextView monoText(Context context, String value, float size, int color, boolean bold) {
        TextView label = text(context, value, size, color, bold);
        label.setFontFeatureSettings("tnum");
        return label;
    }

    static View divider(Context context) {
        View line = new View(context);
        line.setBackgroundColor(line(context));
        line.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, dp(context, 1))));
        return line;
    }

    static TextView button(Context context, String value, boolean primary, Runnable action) {
        TextView button = text(context, value, 14, primary ? onPrimary(context) : accentText(context), true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(context, 44));
        button.setPadding(dp(context, 15), 0, dp(context, 15), 0);
        Drawable base = primary ? gradientBg(context, isDark(context) ? 0xff358c6f : 0xff316a59,
                green(context), Color.TRANSPARENT, 13)
                : bg(context, Color.TRANSPARENT, 13);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(primary ? 0x33ffffff : rippleColor(context)),
                base, bg(context, 0xffffffff, 13)));
        if (primary) button.setElevation(dpF(context, 2f));
        setupButtonBehavior(button, action);
        return button;
    }

    static TextView pillButton(Context context, String value, int fillColor, int textColor, int strokeColor, Runnable action) {
        TextView button = text(context, value, 13, textColor, true);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(context, 36));
        button.setPadding(dp(context, 14), dp(context, 6), dp(context, 14), dp(context, 6));
        Drawable base = outlinedBg(context, fillColor, strokeColor, strokeColor == Color.TRANSPARENT ? 0 : 1, 18);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor(context)), base, bg(context, 0xffffffff, 18)));
        setupButtonBehavior(button, action);
        return button;
    }

    static TextView chip(Context context, String value, int fillColor, int textColor) {
        TextView badge = text(context, value, 12, textColor, true);
        badge.setGravity(Gravity.CENTER);
        badge.setPadding(dp(context, 10), dp(context, 4), dp(context, 10), dp(context, 4));
        badge.setBackground(bg(context, fillColor, 12));
        return badge;
    }

    static int platformAccent(Context context, String platform) {
        boolean dark = isDark(context);
        if (Payment.ALIPAY.equals(platform)) return dark ? 0xff69b1ff : 0xff1677ff;
        if (Payment.WECHAT.equals(platform)) return dark ? 0xff4ade80 : 0xff07c160;
        return dark ? 0xff9ba9a1 : 0xff5a6a62;
    }

    static int platformSoft(Context context, String platform) {
        boolean dark = isDark(context);
        if (Payment.ALIPAY.equals(platform)) return dark ? 0xff1a2b3d : 0xffeaf3ff;
        if (Payment.WECHAT.equals(platform)) return dark ? 0xff173024 : 0xffe7f7ee;
        return dark ? 0xff222b27 : 0xffeef1ec;
    }

    static String platformGlyph(String platform) {
        if (Payment.ALIPAY.equals(platform)) return "支";
        if (Payment.WECHAT.equals(platform)) return "微";
        return "记";
    }

    static TextView platformBadge(Context context, String platform, int sizeDp) {
        TextView badge = text(context, platformGlyph(platform), sizeDp <= 28 ? 12 : 15,
                platformAccent(context, platform), true);
        badge.setGravity(Gravity.CENTER);
        int px = dp(context, sizeDp);
        badge.setLayoutParams(new LinearLayout.LayoutParams(px, px));
        badge.setBackground(bg(context, platformSoft(context, platform), sizeDp / 3));
        return badge;
    }

    static void setupButtonBehavior(View view, Runnable action) {
        view.setFocusable(true);
        view.setClickable(true);
        attachPressFeedback(view, 0.96f);
        view.setOnClickListener(v -> action.run());
        view.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
    }

    static void attachPressFeedback(View view, float pressedScale) {
        view.setOnTouchListener((v, event) -> {
            int action = event.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                v.animate().cancel();
                v.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(90).setInterpolator(EASE_OUT).start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                v.animate().cancel();
                v.animate().scaleX(1f).scaleY(1f).setDuration(170).setInterpolator(EASE_SPRING).start();
            }
            return false;
        });
    }

    static void animateEnter(View view, int delayMs, float translateDp) {
        view.setAlpha(0f);
        view.setTranslationY(dpF(view.getContext(), translateDp));
        view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delayMs)
                .setDuration(260)
                .setInterpolator(EASE_OUT)
                .start();
    }

    static void animateMoney(TextView view, long fromCents, long toCents) {
        if (fromCents == toCents) {
            view.setText(Payment.format(toCents));
            return;
        }
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(320);
        animator.setInterpolator(EASE_OUT);
        animator.addUpdateListener(anim -> {
            float fraction = (float) anim.getAnimatedValue();
            long current = fromCents + Math.round((toCents - fromCents) * fraction);
            view.setText(Payment.format(current));
        });
        animator.start();
    }
}
