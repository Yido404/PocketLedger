package cn.local.pocketledger;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

final class PaymentCard extends LinearLayout {
    private final TextView amount, detail, save;
    private final TextView[] categoryChips;
    private final View countdownBar;
    private String chosenCategory = "";
    private boolean userPickedCategory;
    private boolean exiting;

    PaymentCard(Context context, String platform, Runnable later, Runnable skip, Runnable record, Runnable edit) {
        super(context);
        setOrientation(VERTICAL);
        setClipToPadding(false);
        setBackground(Ui.outlinedBg(context, Ui.paper(context), Ui.line(context), 1, 24));
        setElevation(Ui.dp(context, 14));
        setPadding(Ui.dp(context, 20), Ui.dp(context, 16), Ui.dp(context, 20), Ui.dp(context, 14));

        LinearLayout header = Ui.row(context);
        TextView badge = Ui.platformBadge(context, platform, 24);
        LinearLayout.LayoutParams badgeParams = (LinearLayout.LayoutParams) badge.getLayoutParams();
        badgeParams.setMarginEnd(Ui.dp(context, 8));
        header.addView(badge);
        TextView brand = Ui.text(context, "随手账本 · " + platform, 13, Ui.muted(context), true);
        header.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        if (edit != null) {
            TextView editHint = Ui.text(context, "点此改金额/商户", 11.5f, Ui.mutedLight(context), false);
            header.addView(editHint);
        }
        addView(header);

        amount = Ui.monoText(context, "", 30, Ui.ink(context), true);
        amount.setLetterSpacing(-0.02f);
        amount.setPadding(0, Ui.dp(context, 8), 0, Ui.dp(context, 2));
        if (edit != null) {
            amount.setBackground(Ui.ripple(context, Ui.bg(context, Color.TRANSPARENT, 10), 10));
            Ui.attachPressFeedback(amount, 0.98f);
            amount.setOnClickListener(view -> edit.run());
            amount.setFocusable(true);
        }
        addView(amount);

        detail = Ui.text(context, "", 13.5f, Ui.muted(context), false);
        detail.setMaxLines(2);
        detail.setEllipsize(TextUtils.TruncateAt.END);
        detail.setPadding(0, 0, 0, Ui.dp(context, 10));
        if (edit != null) {
            detail.setOnClickListener(view -> edit.run());
        }
        addView(detail);

        LinearLayout catRow = Ui.row(context);
        catRow.setPadding(0, 0, 0, Ui.dp(context, 10));
        categoryChips = new TextView[Payment.QUICK_CATEGORIES.length];
        for (int i = 0; i < Payment.QUICK_CATEGORIES.length; i++) {
            final String cat = Payment.QUICK_CATEGORIES[i];
            TextView chip = Ui.text(context, cat, 12, Ui.muted(context), true);
            chip.setGravity(Gravity.CENTER);
            chip.setMinHeight(Ui.dp(context, 30));
            chip.setPadding(Ui.dp(context, 4), Ui.dp(context, 4), Ui.dp(context, 4), Ui.dp(context, 4));
            Ui.setupButtonBehavior(chip, () -> {
                userPickedCategory = true;
                chosenCategory = cat.equals(chosenCategory) ? "" : cat;
                refreshCategoryChips();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i < Payment.QUICK_CATEGORIES.length - 1) lp.setMarginEnd(Ui.dp(context, 5));
            categoryChips[i] = chip;
            catRow.addView(chip, lp);
        }
        addView(catRow);
        refreshCategoryChips();

        View divider = Ui.divider(context);
        addView(divider);

        LinearLayout actions = Ui.row(context);
        actions.setPadding(0, Ui.dp(context, 10), 0, 0);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        TextView laterBtn = Ui.button(context, "稍后", false, later);
        TextView skipBtn = Ui.button(context, "跳过", false, skip);
        save = Ui.button(context, "", true, record);
        save.setMinWidth(Ui.dp(context, 76));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-2, -2);
        gap.setMarginEnd(Ui.dp(context, 4));
        actions.addView(laterBtn, gap);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(-2, -2);
        gap2.setMarginEnd(Ui.dp(context, 6));
        actions.addView(skipBtn, gap2);
        actions.addView(save);
        addView(actions);

        FrameLayout track = new FrameLayout(context);
        track.setBackground(Ui.bg(context, Ui.soft(context), 2));
        LinearLayout.LayoutParams trackParams = new LinearLayout.LayoutParams(-1, Ui.dp(context, 3));
        trackParams.topMargin = Ui.dp(context, 10);
        countdownBar = new View(context);
        countdownBar.setBackground(Ui.bg(context, Ui.green(context), 2));
        track.addView(countdownBar, new FrameLayout.LayoutParams(-1, -1));
        track.setVisibility(INVISIBLE);
        addView(track, trackParams);
    }

    private void refreshCategoryChips() {
        Context context = getContext();
        for (int i = 0; i < categoryChips.length; i++) {
            boolean active = Payment.QUICK_CATEGORIES[i].equals(chosenCategory);
            categoryChips[i].setTextColor(active ? Ui.onPrimary(context) : Ui.muted(context));
            categoryChips[i].setBackground(Ui.outlinedBg(context,
                    active ? Ui.green(context) : Ui.fieldBg(context),
                    active ? Ui.green(context) : Ui.line(context), 1, 10));
        }
    }

    String selectedCategory() {
        return chosenCategory;
    }

    void showPayment(Long cents, String merchant, String category) {
        amount.setText(cents == null ? "已付款" : Payment.format(cents));
        if (cents == null) {
            detail.setText(merchant.isEmpty() ? "填写金额后即可记入" : "付给：" + merchant + " · 填写金额后记入");
        } else {
            detail.setText(merchant.isEmpty() ? "未识别收款方 · 可选类型或点上方补充" : "付给：" + merchant);
        }
        save.setText(cents == null ? "填写金额" : "记入");
        if (!userPickedCategory && category != null && !category.isEmpty()) {
            chosenCategory = category;
            refreshCategoryChips();
        }
    }

    void animateIn() {
        exiting = false;
        setAlpha(0f);
        setTranslationY(Ui.dpF(getContext(), 28f));
        setScaleX(0.96f);
        setScaleY(0.96f);
        animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setDuration(260)
                .setInterpolator(Ui.EASE_SPRING)
                .start();
    }

    void startCountdown(long durationMs) {
        View track = (View) countdownBar.getParent();
        track.setVisibility(VISIBLE);
        countdownBar.post(() -> {
            countdownBar.setPivotX(0f);
            countdownBar.setScaleX(1f);
            countdownBar.animate().scaleX(0f)
                    .setDuration(durationMs)
                    .setInterpolator(new LinearInterpolator())
                    .start();
        });
    }

    void animateOut(Runnable onEnd) {
        if (exiting) return;
        exiting = true;
        countdownBar.animate().cancel();
        animate().cancel();
        animate().alpha(0f).translationY(Ui.dpF(getContext(), 22f)).scaleX(0.97f).scaleY(0.97f)
                .setDuration(150)
                .setInterpolator(Ui.EASE_IN)
                .withEndAction(onEnd)
                .start();
    }

    static PaymentCard preview(Context context, Runnable dismiss) {
        long sampleCents = 2800L;
        PaymentCard sample = new PaymentCard(context, Payment.WECHAT, () -> {
            dismiss.run();
            PaymentPrompts.showFeedback(context, Ledger.PENDING, sampleCents, true);
        }, () -> {
            dismiss.run();
            PaymentPrompts.showFeedback(context, Ledger.SKIPPED, sampleCents, true);
        }, () -> {
            dismiss.run();
            PaymentPrompts.showFeedback(context, Ledger.SAVED, sampleCents, true);
        }, null);
        sample.showPayment(sampleCents, "瑞幸咖啡 · 示例付款", "餐饮");
        return sample;
    }
}
