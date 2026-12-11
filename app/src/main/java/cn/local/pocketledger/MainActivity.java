package cn.local.pocketledger;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int PICK_BILL = 20;
    private static final int ALLOW_NOTIFICATIONS = 21;
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("M月d日 HH:mm").withZone(ZONE);
    private static final String[] PLATFORMS = {Payment.ALIPAY, Payment.WECHAT, Payment.OTHER};
    private static final ExecutorService IMPORTER = Executors.newSingleThreadExecutor();
    private final Runnable ledgerChanged = () -> render(0, false);
    private YearMonth month = YearMonth.now(ZONE);
    private boolean analysisWeekly;
    private LocalDate analysisWeekStart = LocalDate.now(ZONE).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    private Ledger ledger;
    private String page = "home";
    private FrameLayout rootContainer;
    private ScrollView scroll;
    private long lastDisplayedTotal = -1;
    private int monthShiftDirection = 0;
    private boolean importing;
    private boolean dialogOpen;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
        }
        ledger = Ledger.get(this);
        PaymentPrompts.channel(this);
        if (state != null) {
            page = state.getString("page", "home");
            month = YearMonth.parse(state.getString("month", month.toString()));
            analysisWeekly = state.getBoolean("analysisWeekly", false);
            String savedWeek = state.getString("analysisWeekStart", null);
            if (savedWeek != null) analysisWeekStart = LocalDate.parse(savedWeek);
        }
        rootContainer = new FrameLayout(this);
        rootContainer.setBackgroundColor(Ui.back(this));
        setContentView(rootContainer);
        syncSystemBars();
        render(0, state == null);
        if (state == null) handleIntent(getIntent());
    }

    private void syncSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                int lightFlags = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(Ui.isDark(this) ? 0 : lightFlags, lightFlags);
            }
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("page", page);
        out.putString("month", month.toString());
        out.putBoolean("analysisWeekly", analysisWeekly);
        out.putString("analysisWeekStart", analysisWeekStart.toString());
        super.onSaveInstanceState(out);
    }

    @Override protected void onResume() {
        super.onResume();
        ledger.observe(ledgerChanged);
        BackgroundPaymentService.startIfEnabled(this);
        if (listenerEnabled() && !PaymentNotifications.connected) {
            android.service.notification.NotificationListenerService.requestRebind(
                    new ComponentName(this, PaymentNotifications.class));
        }
        syncSystemBars();
        render(0, false);
    }

    @Override protected void onPause() {
        ledger.forget(ledgerChanged);
        super.onPause();
    }

    @Override public void onBackPressed() {
        if (page.equals("home")) super.onBackPressed();
        else if (page.equals("skipped")) navigate("pending");
        else navigate("home");
    }

    private void handleIntent(Intent intent) {
        if (BackgroundPaymentService.OPEN_SETTINGS.equals(intent.getAction())) {
            navigate("settings");
            return;
        }
        long id = intent.getLongExtra(PaymentPrompts.ENTRY, -1);
        if (id > 0) {
            Ledger.Entry row = ledger.entry(id);
            if (row != null && row.state == Ledger.PENDING) {
                if (intent.getBooleanExtra("edit_amount", false)) edit(row);
                else confirm(row);
            }
        }
    }

    private int dp(int value) { return Ui.dp(this, value); }

    private int pageDepth(String name) {
        switch (name) {
            case "pending":
            case "settings":
            case "analysis":
                return 1;
            case "skipped":
                return 2;
            default:
                return 0;
        }
    }

    private void render() {
        render(0, false);
    }

    private void render(int transitionDirection, boolean staggerEnter) {
        rootContainer.setBackgroundColor(Ui.back(this));
        ScrollView previous = scroll;
        int offset = transitionDirection == 0 && previous != null ? previous.getScrollY() : 0;

        ScrollView next = new ScrollView(this);
        next.setBackgroundColor(Ui.back(this));
        next.setFillViewport(true);
        next.setClipToPadding(false);
        next.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        next.setOnApplyWindowInsetsListener((view, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(
                        WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                view.setPadding(safe.left, safe.top, safe.right, safe.bottom);
            }
            return insets;
        });

        LinearLayout body = Ui.column(this);
        body.setClipToPadding(false);
        body.setPadding(dp(20), dp(12), dp(20), dp(28));
        next.addView(body);

        switch (page) {
            case "pending": renderPending(body, Ledger.PENDING, staggerEnter); break;
            case "skipped": renderPending(body, Ledger.SKIPPED, staggerEnter); break;
            case "settings": renderSettings(body, staggerEnter); break;
            case "analysis": renderAnalysis(body, staggerEnter); break;
            default: renderHome(body, staggerEnter); break;
        }

        scroll = next;
        rootContainer.addView(next, new FrameLayout.LayoutParams(-1, -1));
        next.requestApplyInsets();

        if (previous != null && transitionDirection != 0) {
            float shift = Ui.dpF(this, 36f) * transitionDirection;
            next.setAlpha(0f);
            next.setTranslationX(shift);
            next.animate()
                    .alpha(1f)
                    .translationX(0f)
                    .setDuration(240)
                    .setInterpolator(Ui.EASE_OUT)
                    .start();
            previous.animate()
                    .alpha(0f)
                    .translationX(-shift * 0.65f)
                    .setDuration(180)
                    .setInterpolator(Ui.EASE_IN)
                    .withEndAction(() -> rootContainer.removeView(previous))
                    .start();
        } else {
            if (previous != null) rootContainer.removeView(previous);
            if (offset > 0) next.post(() -> next.scrollTo(0, offset));
        }
        monthShiftDirection = 0;
    }

    private void navigate(String destination) {
        if (destination.equals(page)) return;
        int direction = pageDepth(destination) >= pageDepth(page) ? 1 : -1;
        page = destination;
        render(direction, true);
    }

    private void toolbar(LinearLayout body, String title, String badgeText, String action, Runnable callback) {
        toolbar(body, title, badgeText, null, null, action, callback);
    }

    private void toolbar(LinearLayout body, String title, String badgeText,
                         String secondaryAction, Runnable secondaryCallback,
                         String action, Runnable callback) {
        LinearLayout bar = Ui.row(this);
        bar.setPadding(0, dp(2), 0, dp(2));
        if (!page.equals("home")) {
            TextView back = Ui.pillButton(this, "‹", Ui.paper(this), Ui.ink(this), Ui.line(this),
                    () -> navigate(page.equals("skipped") ? "pending" : "home"));
            back.setTextSize(22);
            back.setMinWidth(dp(40));
            back.setMinHeight(dp(40));
            back.setPadding(dp(12), 0, dp(12), dp(2));
            back.setContentDescription("返回");
            LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(-2, -2);
            backParams.setMarginEnd(dp(12));
            bar.addView(back, backParams);
        }
        LinearLayout titleGroup = Ui.row(this);
        titleGroup.addView(Ui.text(this, title, 23, Ui.ink(this), true));
        if (badgeText != null && !badgeText.isEmpty()) {
            TextView countChip = Ui.chip(this, badgeText, Ui.soft(this), Ui.accentText(this));
            LinearLayout.LayoutParams chipParams = new LinearLayout.LayoutParams(-2, -2);
            chipParams.setMarginStart(dp(8));
            titleGroup.addView(countChip, chipParams);
        }
        bar.addView(titleGroup, weighted());
        if (secondaryAction != null && secondaryCallback != null) {
            TextView sec = Ui.pillButton(this, secondaryAction, Ui.soft(this), Ui.accentText(this), Color.TRANSPARENT, secondaryCallback);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2);
            sp.setMarginEnd(dp(8));
            bar.addView(sec, sp);
        }
        if (action != null) {
            bar.addView(Ui.pillButton(this, action, Ui.paper(this), Ui.accentText(this), Ui.line(this), callback));
        }
        body.addView(bar);
        space(body, 14);
    }

    private void renderHome(LinearLayout body, boolean staggerEnter) {
        toolbar(body, "随手账本", null, "分析", () -> navigate("analysis"), "设置", () -> navigate("settings"));
        long start = month.atDay(1).atStartOfDay(ZONE).toInstant().toEpochMilli();
        long end = month.plusMonths(1).atDay(1).atStartOfDay(ZONE).toInstant().toEpochMilli();
        List<Ledger.Entry> records = ledger.entries(Ledger.SAVED, start, end);
        long total = 0, alipay = 0, wechat = 0;
        for (Ledger.Entry entry : records) {
            if (entry.cents == null) continue;
            total += entry.cents;
            if (Payment.ALIPAY.equals(entry.platform)) alipay += entry.cents;
            if (Payment.WECHAT.equals(entry.platform)) wechat += entry.cents;
        }
        long other = total - alipay - wechat;

        int heroText = Ui.onPrimary(this);
        int heroSub = 0xffcbe2d5;
        LinearLayout summary = Ui.column(this);
        summary.setBackground(Ui.gradientBg(this, Ui.greenLight(this), Ui.greenDark(this),
                Ui.isDark(this) ? 0x2effffff : 0x26ffffff, 24));
        summary.setElevation(Ui.dpF(this, 8f));
        summary.setPadding(dp(20), dp(18), dp(20), dp(20));

        LinearLayout topBar = Ui.row(this);
        LinearLayout monthPill = Ui.row(this);
        monthPill.setBackground(Ui.bg(this, 0x22ffffff, 16));
        monthPill.setPadding(dp(4), dp(2), dp(4), dp(2));
        monthPill.addView(monthButton("‹", "上个月", -1));
        TextView period = Ui.text(this, month.getYear() + " 年 " + month.getMonthValue() + " 月", 13.5f, heroText, true);
        period.setPadding(dp(6), 0, dp(6), 0);
        monthPill.addView(period);
        monthPill.addView(monthButton("›", "下个月", 1));
        topBar.addView(monthPill);
        topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        TextView countTag = Ui.chip(this, records.size() + " 笔", 0x1effffff, 0xffe4f0e8);
        topBar.addView(countTag);
        summary.addView(topBar);

        space(summary, 14);
        summary.addView(Ui.text(this, month.equals(YearMonth.now(ZONE)) ? "本月支出" : "当月支出", 13, heroSub, false));
        TextView amount = Ui.monoText(this, Payment.format(total), 38, heroText, true);
        amount.setLetterSpacing(-0.025f);
        amount.setPadding(0, dp(2), 0, 0);
        if (lastDisplayedTotal >= 0 && lastDisplayedTotal != total && monthShiftDirection != 0) {
            Ui.animateMoney(amount, lastDisplayedTotal, total);
        }
        lastDisplayedTotal = total;
        summary.addView(amount);

        if (total > 0) {
            space(summary, 14);
            summary.addView(proportionBar(total, alipay, wechat, other));
        }

        space(summary, 14);
        View heroDivider = new View(this);
        heroDivider.setBackgroundColor(0x20ffffff);
        summary.addView(heroDivider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        space(summary, 14);

        LinearLayout breakdown = Ui.row(this);
        breakdown.addView(platformTotal(Payment.ALIPAY, 0xff7cc0ff, alipay), weighted());
        breakdown.addView(platformTotal(Payment.WECHAT, 0xff62e6a8, wechat), weighted());
        if (other > 0) breakdown.addView(platformTotal("其他", 0xffd2ddd6, other), weighted());
        summary.addView(breakdown);
        body.addView(summary);
        if (staggerEnter) Ui.animateEnter(summary, 0, 12f);
        space(body, 12);

        int pending = ledger.countPending();
        LinearLayout inbox = card(14);
        inbox.setBackground(Ui.ripple(this, Ui.outlinedBg(this, Ui.paper(this), Ui.line(this), 1, 20), 20));
        Ui.setupButtonBehavior(inbox, () -> navigate("pending"));
        LinearLayout inboxRow = Ui.row(this);
        LinearLayout inboxCopy = Ui.column(this);
        inboxCopy.addView(Ui.text(this, "待确认", 15.5f, Ui.ink(this), true));
        TextView inboxSub = Ui.text(this, pending > 0 ? "有新识别的付款等你核对" : "所有付款都已处理完毕",
                12, Ui.muted(this), false);
        inboxSub.setPadding(0, dp(2), 0, 0);
        inboxCopy.addView(inboxSub);
        inboxRow.addView(inboxCopy, weighted());
        TextView inboxBadge = pending > 0
                ? Ui.chip(this, pending + " 笔  ›", Ui.green(this), Ui.onPrimary(this))
                : Ui.chip(this, "查看  ›", Ui.soft(this), Ui.accentText(this));
        inboxBadge.setPadding(dp(12), dp(6), dp(12), dp(6));
        inboxRow.addView(inboxBadge);
        inbox.addView(inboxRow);
        body.addView(inbox);
        if (staggerEnter) Ui.animateEnter(inbox, 35, 12f);

        if (!screenEnabled() || !screenConnected()) {
            space(body, 10);
            boolean enabled = screenEnabled();
            LinearLayout banner = Ui.row(this);
            banner.setBackground(Ui.ripple(this, Ui.outlinedBg(this, Ui.warnBg(this), Ui.warnBorder(this), 1, 16), 16));
            banner.setPadding(dp(16), dp(12), dp(14), dp(12));
            Ui.setupButtonBehavior(banner, () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
            TextView warnCopy = Ui.text(this,
                    enabled ? "付款页面识别被系统断开，需重新开关无障碍以恢复弹出"
                            : "付款页面识别已关闭，无法自动弹出记账卡片",
                    13, Ui.warnInk(this), false);
            banner.addView(warnCopy, weighted());
            TextView warnAction = Ui.text(this, enabled ? "去恢复 ›" : "去开启 ›", 13, Ui.warnInk(this), true);
            warnAction.setPadding(dp(8), 0, 0, 0);
            banner.addView(warnAction);
            body.addView(banner);
        } else if (!listenerEnabled()) {
            space(body, 10);
            LinearLayout banner = Ui.row(this);
            banner.setBackground(Ui.ripple(this, Ui.outlinedBg(this, Ui.warnBg(this), Ui.warnBorder(this), 1, 16), 16));
            banner.setPadding(dp(16), dp(12), dp(14), dp(12));
            Ui.setupButtonBehavior(banner, () -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
            TextView warnCopy = Ui.text(this, "建议同时开启付款通知识别，无结果页或免密支付也能识别", 13, Ui.warnInk(this), false);
            banner.addView(warnCopy, weighted());
            TextView warnAction = Ui.text(this, "去开启 ›", 13, Ui.warnInk(this), true);
            warnAction.setPadding(dp(8), 0, 0, 0);
            banner.addView(warnAction);
            body.addView(banner);
        }

        space(body, 18);
        LinearLayout header = Ui.row(this);
        header.addView(Ui.text(this, "交易明细", 17.5f, Ui.ink(this), true), weighted());
        header.addView(Ui.button(this, "＋ 补记", true, () -> edit(null)));
        body.addView(header);
        space(body, 10);

        LinearLayout listCard = renderRows(body, records, "这个月还没有记入的支出", staggerEnter);
        if (monthShiftDirection != 0) {
            listCard.setAlpha(0f);
            listCard.setTranslationX(Ui.dpF(this, 18f) * monthShiftDirection);
            listCard.animate().alpha(1f).translationX(0f).setDuration(220).setInterpolator(Ui.EASE_OUT).start();
        }
    }

    private LinearLayout proportionBar(long total, long alipay, long wechat, long other) {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackground(Ui.bg(this, 0x24ffffff, 4));
        bar.setPadding(dp(2), dp(2), dp(2), dp(2));
        bar.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(8)));
        addProportionSegment(bar, alipay, total, 0xff7cc0ff, wechat > 0 || other > 0);
        addProportionSegment(bar, wechat, total, 0xff62e6a8, other > 0);
        addProportionSegment(bar, other, total, 0xffd2ddd6, false);
        return bar;
    }

    private void addProportionSegment(LinearLayout bar, long part, long total, int color, boolean hasRightNeighbor) {
        if (part <= 0) return;
        View segment = new View(this);
        segment.setBackground(Ui.bg(this, color, 3));
        float weight = Math.max(0.03f, (float) part / total);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -1, weight);
        if (hasRightNeighbor) params.setMarginEnd(dp(3));
        bar.addView(segment, params);
    }

    private TextView monthButton(String label, String description, int change) {
        TextView button = Ui.text(this, label, 20, Ui.onPrimary(this), true);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(dp(34));
        button.setMinHeight(dp(34));
        button.setBackground(Ui.ripple(this, Ui.bg(this, Color.TRANSPARENT, 14), 14));
        button.setContentDescription(description);
        Ui.setupButtonBehavior(button, () -> {
            monthShiftDirection = change;
            month = month.plusMonths(change);
            render(0, false);
        });
        return button;
    }

    private LinearLayout platformTotal(String platform, int dotColor, long cents) {
        LinearLayout block = Ui.column(this);
        LinearLayout labelRow = Ui.row(this);
        View dot = new View(this);
        dot.setBackground(Ui.bg(this, dotColor, 4));
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dp(7), dp(7));
        dotParams.setMarginEnd(dp(6));
        labelRow.addView(dot, dotParams);
        labelRow.addView(Ui.text(this, platform, 12, 0xffcde2d6, false));
        block.addView(labelRow);
        TextView value = Ui.monoText(this, Payment.format(cents), 15.5f, Ui.onPrimary(this), true);
        value.setPadding(0, dp(3), 0, 0);
        block.addView(value);
        return block;
    }

    private void renderAnalysis(LinearLayout body, boolean staggerEnter) {
        toolbar(body, "消费分析", null, null, null);

        // Segmented toggle: Monthly vs Weekly
        LinearLayout switcher = Ui.row(this);
        switcher.setBackground(Ui.outlinedBg(this, Ui.paper(this), Ui.line(this), 1, 16));
        switcher.setPadding(dp(4), dp(4), dp(4), dp(4));
        switcher.addView(analysisModeTab("按月分析", !analysisWeekly, () -> {
            if (analysisWeekly) {
                analysisWeekly = false;
                render(0, true);
            }
        }), weighted());
        switcher.addView(analysisModeTab("按周分析", analysisWeekly, () -> {
            if (!analysisWeekly) {
                analysisWeekly = true;
                render(0, true);
            }
        }), weighted());
        body.addView(switcher);
        space(body, 14);

        LocalDate today = LocalDate.now(ZONE);
        LocalDate startDate, endExclusive, prevStart, prevEnd;
        String periodTitle;
        boolean currentPeriod;
        int avgDays;
        if (analysisWeekly) {
            startDate = analysisWeekStart;
            endExclusive = startDate.plusDays(7);
            prevStart = startDate.minusWeeks(1);
            prevEnd = startDate;
            LocalDate sunday = startDate.plusDays(6);
            periodTitle = startDate.getMonthValue() + "/" + startDate.getDayOfMonth() + " - "
                    + sunday.getMonthValue() + "/" + sunday.getDayOfMonth();
            currentPeriod = !today.isBefore(startDate) && today.isBefore(endExclusive);
            avgDays = currentPeriod ? Math.max(1, today.getDayOfWeek().getValue()) : 7;
        } else {
            startDate = month.atDay(1);
            endExclusive = month.plusMonths(1).atDay(1);
            prevStart = month.minusMonths(1).atDay(1);
            prevEnd = startDate;
            periodTitle = month.getYear() + " 年 " + month.getMonthValue() + " 月";
            currentPeriod = month.equals(YearMonth.now(ZONE));
            avgDays = currentPeriod ? Math.max(1, today.getDayOfMonth()) : month.lengthOfMonth();
        }

        long startMs = startDate.atStartOfDay(ZONE).toInstant().toEpochMilli();
        long endMs = endExclusive.atStartOfDay(ZONE).toInstant().toEpochMilli();
        long prevStartMs = prevStart.atStartOfDay(ZONE).toInstant().toEpochMilli();
        long prevEndMs = prevEnd.atStartOfDay(ZONE).toInstant().toEpochMilli();

        List<Ledger.Entry> records = ledger.entries(Ledger.SAVED, startMs, endMs);
        List<Ledger.Entry> prevRecords = ledger.entries(Ledger.SAVED, prevStartMs, prevEndMs);

        long total = 0, maxSingle = 0, prevTotal = 0;
        long alipay = 0, wechat = 0, other = 0;
        int alipayCount = 0, wechatCount = 0, otherCount = 0;
        Map<String, long[]> catStats = new LinkedHashMap<>();

        String[] bucketLabels;
        long[] bucketValues;
        if (analysisWeekly) {
            bucketLabels = new String[]{"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
            bucketValues = new long[7];
        } else {
            int monthDays = month.lengthOfMonth();
            int buckets = monthDays > 28 ? 5 : 4;
            bucketLabels = new String[buckets];
            bucketValues = new long[buckets];
            bucketLabels[0] = "1-7日";
            bucketLabels[1] = "8-14日";
            bucketLabels[2] = "15-21日";
            bucketLabels[3] = "22-28日";
            if (buckets == 5) bucketLabels[4] = monthDays == 29 ? "29日" : "29-" + monthDays + "日";
        }

        for (Ledger.Entry e : prevRecords) {
            if (e.cents != null) prevTotal += e.cents;
        }
        for (Ledger.Entry e : records) {
            if (e.cents == null) continue;
            long c = e.cents;
            total += c;
            if (c > maxSingle) maxSingle = c;
            if (Payment.ALIPAY.equals(e.platform)) {
                alipay += c;
                alipayCount++;
            } else if (Payment.WECHAT.equals(e.platform)) {
                wechat += c;
                wechatCount++;
            } else {
                other += c;
                otherCount++;
            }
            String cat = e.category.isEmpty() ? "未分类" : e.category;
            long[] stat = catStats.get(cat);
            if (stat == null) {
                stat = new long[2];
                catStats.put(cat, stat);
            }
            stat[0] += c;
            stat[1]++;

            LocalDate entryDate = Instant.ofEpochMilli(e.time).atZone(ZONE).toLocalDate();
            if (analysisWeekly) {
                int idx = entryDate.getDayOfWeek().getValue() - 1;
                if (idx >= 0 && idx < 7) bucketValues[idx] += c;
            } else {
                int idx = Math.min(bucketValues.length - 1, Math.max(0, (entryDate.getDayOfMonth() - 1) / 7));
                bucketValues[idx] += c;
            }
        }

        long dailyAvg = total == 0 ? 0 : Math.round((double) total / avgDays);

        // Hero Summary Card
        int heroText = Ui.onPrimary(this);
        LinearLayout hero = Ui.column(this);
        hero.setBackground(Ui.gradientBg(this, Ui.greenLight(this), Ui.greenDark(this),
                Ui.isDark(this) ? 0x2effffff : 0x26ffffff, 24));
        hero.setElevation(Ui.dpF(this, 8f));
        hero.setPadding(dp(20), dp(18), dp(20), dp(20));

        LinearLayout navBar = Ui.row(this);
        LinearLayout periodPill = Ui.row(this);
        periodPill.setBackground(Ui.bg(this, 0x22ffffff, 16));
        periodPill.setPadding(dp(4), dp(2), dp(4), dp(2));
        periodPill.addView(periodStepButton("‹", analysisWeekly ? "上一周" : "上个月", -1));
        TextView periodText = Ui.text(this, periodTitle, 13, heroText, true);
        periodText.setPadding(dp(6), 0, dp(6), 0);
        periodPill.addView(periodText);
        periodPill.addView(periodStepButton("›", analysisWeekly ? "下一周" : "下个月", 1));
        navBar.addView(periodPill);
        navBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        navBar.addView(Ui.chip(this, deltaLabel(total, prevTotal, analysisWeekly), 0x22ffffff, 0xffe4f0e8));
        hero.addView(navBar);

        space(hero, 14);
        String totalCaption = analysisWeekly
                ? (currentPeriod ? "本周累计支出" : "当周累计支出")
                : (currentPeriod ? "本月累计支出" : "当月累计支出");
        hero.addView(Ui.text(this, totalCaption, 13, 0xffcbe2d5, false));
        TextView totalText = Ui.monoText(this, Payment.format(total), 36, heroText, true);
        totalText.setLetterSpacing(-0.025f);
        totalText.setPadding(0, dp(2), 0, 0);
        hero.addView(totalText);

        space(hero, 14);
        View heroDiv = new View(this);
        heroDiv.setBackgroundColor(0x20ffffff);
        hero.addView(heroDiv, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));
        space(hero, 14);

        LinearLayout metrics = Ui.row(this);
        metrics.addView(heroMetric("日均支出", Payment.format(dailyAvg)), weighted());
        metrics.addView(heroMetric("消费笔数", records.size() + " 笔"), weighted());
        metrics.addView(heroMetric("单笔最高", Payment.format(maxSingle)), weighted());
        hero.addView(metrics);
        body.addView(hero);
        if (staggerEnter) Ui.animateEnter(hero, 0, 12f);
        space(body, 14);

        // Trend Bar Chart Card
        LinearLayout trendCard = card(16);
        LinearLayout trendHead = Ui.row(this);
        trendHead.addView(Ui.text(this, analysisWeekly ? "每日支出趋势" : "月内各周趋势", 16, Ui.ink(this), true), weighted());
        long bucketAvg = total == 0 ? 0 : Math.round((double) total / (analysisWeekly ? avgDays : bucketValues.length));
        trendHead.addView(Ui.text(this, total > 0 ? "虚线 · 均值 " + Payment.format(bucketAvg) : "暂无数据",
                11.5f, Ui.mutedLight(this), false));
        trendCard.addView(trendHead);
        space(trendCard, 8);
        TrendChartView chart = new TrendChartView(this, bucketLabels, bucketValues, bucketAvg);
        trendCard.addView(chart, new LinearLayout.LayoutParams(-1, dp(178)));
        chart.animateBars();
        body.addView(trendCard);
        if (staggerEnter) Ui.animateEnter(trendCard, 40, 12f);

        if (total == 0) {
            space(body, 14);
            LinearLayout emptyCard = card(16);
            TextView empty = Ui.text(this, analysisWeekly ? "这一周还没有已记入的支出" : "这个月还没有已记入的支出",
                    14.5f, Ui.muted(this), false);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(0, dp(20), 0, dp(20));
            emptyCard.addView(empty);
            body.addView(emptyCard);
            return;
        }

        // Category Breakdown Card
        space(body, 14);
        LinearLayout catCard = card(16);
        LinearLayout catHead = Ui.row(this);
        catHead.addView(Ui.text(this, "消费分类占比", 16, Ui.ink(this), true), weighted());
        catHead.addView(Ui.text(this, catStats.size() + " 个分类", 12, Ui.mutedLight(this), false));
        catCard.addView(catHead);
        space(catCard, 12);

        List<Map.Entry<String, long[]>> sortedCats = new ArrayList<>(catStats.entrySet());
        Collections.sort(sortedCats, (a, b) -> Long.compare(b.getValue()[0], a.getValue()[0]));
        for (int i = 0; i < sortedCats.size(); i++) {
            if (i > 0) space(catCard, 12);
            Map.Entry<String, long[]> item = sortedCats.get(i);
            String catName = item.getKey();
            long catCents = item.getValue()[0];
            long catCount = item.getValue()[1];
            float ratio = (float) catCents / total;
            int catColor = categoryColor(catName);

            LinearLayout rowTop = Ui.row(this);
            View dot = new View(this);
            dot.setBackground(Ui.bg(this, catColor, 5));
            LinearLayout.LayoutParams dpDot = new LinearLayout.LayoutParams(dp(9), dp(9));
            dpDot.setMarginEnd(dp(8));
            rowTop.addView(dot, dpDot);
            rowTop.addView(Ui.text(this, catName, 14.5f, Ui.ink(this), true));
            TextView countTxt = Ui.text(this, "  " + catCount + " 笔", 12, Ui.mutedLight(this), false);
            rowTop.addView(countTxt, weighted());
            rowTop.addView(Ui.monoText(this, Payment.format(catCents), 14.5f, Ui.ink(this), true));
            TextView pctTxt = Ui.monoText(this, String.format(Locale.CHINA, "  %.1f%%", ratio * 100f),
                    12, Ui.muted(this), false);
            rowTop.addView(pctTxt);
            catCard.addView(rowTop);
            space(catCard, 6);
            catCard.addView(progressStrip(ratio, catColor));
        }
        body.addView(catCard);
        if (staggerEnter) Ui.animateEnter(catCard, 75, 12f);

        // Payment Platform Breakdown Card
        space(body, 14);
        LinearLayout platCard = card(16);
        platCard.addView(Ui.text(this, "支付方式分布", 16, Ui.ink(this), true));
        space(platCard, 12);
        String[] pNames = {Payment.ALIPAY, Payment.WECHAT, Payment.OTHER};
        long[] pTotals = {alipay, wechat, other};
        int[] pCounts = {alipayCount, wechatCount, otherCount};
        boolean firstPlat = true;
        for (int i = 0; i < pNames.length; i++) {
            if (pTotals[i] <= 0) continue;
            if (!firstPlat) space(platCard, 12);
            firstPlat = false;
            float ratio = (float) pTotals[i] / total;
            LinearLayout pRow = Ui.row(this);
            TextView badge = Ui.platformBadge(this, pNames[i], 28);
            LinearLayout.LayoutParams bp = (LinearLayout.LayoutParams) badge.getLayoutParams();
            bp.setMarginEnd(dp(10));
            pRow.addView(badge);
            pRow.addView(Ui.text(this, pNames[i], 14.5f, Ui.ink(this), true));
            pRow.addView(Ui.text(this, "  " + pCounts[i] + " 笔", 12, Ui.mutedLight(this), false), weighted());
            pRow.addView(Ui.monoText(this, Payment.format(pTotals[i]), 14.5f, Ui.ink(this), true));
            pRow.addView(Ui.monoText(this, String.format(Locale.CHINA, "  %.1f%%", ratio * 100f),
                    12, Ui.muted(this), false));
            platCard.addView(pRow);
            space(platCard, 6);
            platCard.addView(progressStrip(ratio, Ui.platformAccent(this, pNames[i])));
        }
        body.addView(platCard);
        if (staggerEnter) Ui.animateEnter(platCard, 110, 12f);

        // Top 5 Largest Expenses Card
        List<Ledger.Entry> topList = new ArrayList<>();
        for (Ledger.Entry e : records) {
            if (e.cents != null) topList.add(e);
        }
        Collections.sort(topList, (a, b) -> Long.compare(b.cents, a.cents));
        int topCount = Math.min(5, topList.size());
        if (topCount > 0) {
            space(body, 14);
            LinearLayout topCard = card(12);
            LinearLayout topHead = Ui.row(this);
            topHead.setPadding(dp(6), dp(4), dp(6), dp(8));
            topHead.addView(Ui.text(this, "大额支出排行", 16, Ui.ink(this), true), weighted());
            topHead.addView(Ui.text(this, "Top " + topCount, 12, Ui.mutedLight(this), true));
            topCard.addView(topHead);
            for (int i = 0; i < topCount; i++) {
                if (i > 0) topCard.addView(Ui.divider(this));
                Ledger.Entry entry = topList.get(i);
                LinearLayout row = Ui.row(this);
                row.setMinimumHeight(dp(58));
                row.setPadding(dp(6), dp(8), dp(6), dp(8));
                row.setBackground(Ui.ripple(this, Ui.bg(this, Color.TRANSPARENT, 12), 12));

                TextView rank = Ui.monoText(this, String.valueOf(i + 1), 13,
                        i == 0 ? Ui.onPrimary(this) : Ui.accentText(this), true);
                rank.setGravity(Gravity.CENTER);
                rank.setBackground(Ui.bg(this, i == 0 ? Ui.green(this) : Ui.soft(this), 10));
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(26), dp(26));
                rp.setMarginEnd(dp(10));
                row.addView(rank, rp);

                LinearLayout info = Ui.column(this);
                String titleText = !entry.merchant.isEmpty() ? entry.merchant
                        : !entry.category.isEmpty() ? entry.category + "支出" : entry.platform + "付款";
                TextView name = Ui.text(this, titleText, 14.5f, Ui.ink(this), true);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                info.addView(name);
                String sub = (entry.category.isEmpty() ? entry.platform : entry.category + " · " + entry.platform)
                        + " · " + TIMESTAMP.format(Instant.ofEpochMilli(entry.time));
                info.addView(Ui.text(this, sub, 11.5f, Ui.muted(this), false));
                row.addView(info, weighted());

                TextView amt = Ui.monoText(this, Payment.format(entry.cents), 15.5f, Ui.ink(this), true);
                amt.setPadding(dp(8), 0, 0, 0);
                row.addView(amt);

                Ui.attachPressFeedback(row, 0.985f);
                row.setOnClickListener(v -> edit(entry));
                topCard.addView(row);
            }
            body.addView(topCard);
            if (staggerEnter) Ui.animateEnter(topCard, 145, 12f);
        }
    }

    private TextView analysisModeTab(String label, boolean active, Runnable onClick) {
        TextView tab = Ui.text(this, label, 14, active ? Ui.onPrimary(this) : Ui.muted(this), true);
        tab.setGravity(Gravity.CENTER);
        tab.setMinHeight(dp(40));
        tab.setBackground(Ui.bg(this, active ? Ui.green(this) : Color.TRANSPARENT, 12));
        Ui.setupButtonBehavior(tab, onClick);
        return tab;
    }

    private TextView periodStepButton(String label, String description, int change) {
        TextView button = Ui.text(this, label, 20, Ui.onPrimary(this), true);
        button.setGravity(Gravity.CENTER);
        button.setMinWidth(dp(34));
        button.setMinHeight(dp(34));
        button.setBackground(Ui.ripple(this, Ui.bg(this, Color.TRANSPARENT, 14), 14));
        button.setContentDescription(description);
        Ui.setupButtonBehavior(button, () -> {
            if (analysisWeekly) analysisWeekStart = analysisWeekStart.plusWeeks(change);
            else month = month.plusMonths(change);
            render(0, false);
        });
        return button;
    }

    private LinearLayout heroMetric(String label, String value) {
        LinearLayout col = Ui.column(this);
        col.addView(Ui.text(this, label, 11.5f, 0xffcbe2d5, false));
        TextView val = Ui.monoText(this, value, 15, Ui.onPrimary(this), true);
        val.setPadding(0, dp(3), 0, 0);
        col.addView(val);
        return col;
    }

    private String deltaLabel(long current, long previous, boolean weekly) {
        String unit = weekly ? "上周" : "上月";
        if (previous <= 0) return current > 0 ? unit + "无支出" : "持平";
        double pct = (current - previous) * 100.0 / previous;
        if (Math.abs(pct) < 0.05) return "较" + unit + " 持平";
        if (Math.abs(pct) >= 100) return String.format(Locale.CHINA, "较%s %+.0f%%", unit, pct);
        return String.format(Locale.CHINA, "较%s %+.1f%%", unit, pct);
    }

    private LinearLayout progressStrip(float ratio, int color) {
        LinearLayout track = new LinearLayout(this);
        track.setOrientation(LinearLayout.HORIZONTAL);
        track.setBackground(Ui.bg(this, Ui.soft(this), 4));
        track.setLayoutParams(new LinearLayout.LayoutParams(-1, dp(7)));
        float filled = Math.max(0.03f, Math.min(1f, ratio));
        View fill = new View(this);
        fill.setBackground(Ui.bg(this, color, 4));
        track.addView(fill, new LinearLayout.LayoutParams(0, -1, filled));
        if (filled < 1f) {
            track.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f - filled));
        }
        return track;
    }

    private int categoryColor(String cat) {
        boolean dark = Ui.isDark(this);
        switch (cat) {
            case "餐饮": return dark ? 0xfff59e0b : 0xffd97706;
            case "购物": return dark ? 0xff60a5fa : 0xff2563eb;
            case "交通": return dark ? 0xff2dd4bf : 0xff0d9488;
            case "日用": return dark ? 0xff86efac : 0xff16a34a;
            case "娱乐": return dark ? 0xffc084fc : 0xff9333ea;
            case "转账": return dark ? 0xff67c99e : 0xff275749;
            case "缴费": return dark ? 0xff93c5fd : 0xff4f46e5;
            case "医疗": return dark ? 0xfffb7185 : 0xffe11d48;
            default: return dark ? 0xff9ba9a1 : 0xff64748b;
        }
    }

    private void renderPending(LinearLayout body, int state, boolean staggerEnter) {
        boolean pending = state == Ledger.PENDING;
        List<Ledger.Entry> entries = ledger.entries(state, Long.MIN_VALUE, Long.MAX_VALUE);
        String badge = entries.isEmpty() ? null : entries.size() + " 笔";
        toolbar(body, pending ? "待确认" : "已跳过", badge,
                pending ? "已跳过" : null, () -> navigate("skipped"));
        renderRows(body, entries, pending ? "没有待确认的付款" : "没有已跳过的付款", staggerEnter);
    }

    private LinearLayout renderRows(LinearLayout body, List<Ledger.Entry> entries, String empty, boolean staggerEnter) {
        LinearLayout list = card(8);
        if (entries.isEmpty()) {
            LinearLayout emptyBox = Ui.column(this);
            emptyBox.setGravity(Gravity.CENTER);
            emptyBox.setPadding(dp(16), dp(36), dp(16), dp(36));
            TextView icon = Ui.text(this, "账", 18, Ui.accentText(this), true);
            icon.setGravity(Gravity.CENTER);
            icon.setBackground(Ui.bg(this, Ui.soft(this), 22));
            emptyBox.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));
            space(emptyBox, 10);
            TextView hint = Ui.text(this, empty, 14.5f, Ui.muted(this), false);
            hint.setGravity(Gravity.CENTER);
            emptyBox.addView(hint);
            list.addView(emptyBox);
        }
        int index = 0;
        for (Ledger.Entry entry : entries) {
            if (list.getChildCount() > 0) {
                View divider = Ui.divider(this);
                LinearLayout.LayoutParams divParams = (LinearLayout.LayoutParams) divider.getLayoutParams();
                divParams.setMarginStart(dp(58));
                divParams.setMarginEnd(dp(10));
                list.addView(divider, divParams);
            }
            LinearLayout line = Ui.row(this);
            line.setMinimumHeight(dp(66));
            line.setPadding(dp(10), dp(10), dp(10), dp(10));
            line.setBackground(Ui.ripple(this, Ui.bg(this, Color.TRANSPARENT, 14), 14));

            TextView badge = Ui.platformBadge(this, entry.platform, 38);
            LinearLayout.LayoutParams badgeParams = (LinearLayout.LayoutParams) badge.getLayoutParams();
            badgeParams.setMarginEnd(dp(12));
            line.addView(badge);

            LinearLayout words = Ui.column(this);
            LinearLayout titleLine = Ui.row(this);
            String titleText = !entry.merchant.isEmpty() ? entry.merchant
                    : !entry.category.isEmpty() ? entry.category + "支出"
                    : entry.platform + "付款";
            TextView name = Ui.text(this, titleText, 15.5f, Ui.ink(this), true);
            name.setMaxLines(1);
            name.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nameParams = new LinearLayout.LayoutParams(0, -2, 1);
            titleLine.addView(name, nameParams);
            if (!entry.category.isEmpty()) {
                TextView catTag = Ui.chip(this, entry.category, Ui.soft(this), Ui.accentText(this));
                catTag.setTextSize(11);
                catTag.setPadding(dp(7), dp(2), dp(7), dp(2));
                LinearLayout.LayoutParams catParams = new LinearLayout.LayoutParams(-2, -2);
                catParams.setMarginStart(dp(6));
                titleLine.addView(catTag, catParams);
            }
            words.addView(titleLine);
            TextView meta = Ui.text(this, entry.platform + " · " + TIMESTAMP.format(Instant.ofEpochMilli(entry.time)),
                    12, Ui.muted(this), false);
            meta.setPadding(0, dp(3), 0, 0);
            words.addView(meta);
            line.addView(words, weighted());

            if (entry.cents == null) {
                TextView missing = Ui.chip(this, "待填金额", Ui.warnBg(this), Ui.warnInk(this));
                LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
                p.setMarginStart(dp(8));
                line.addView(missing, p);
            } else {
                int amountColor = entry.state == Ledger.SKIPPED ? Ui.muted(this)
                        : entry.state == Ledger.PENDING ? Ui.accentText(this) : Ui.ink(this);
                TextView amount = Ui.monoText(this, Payment.format(entry.cents), 16, amountColor, true);
                amount.setPadding(dp(10), 0, 0, 0);
                line.addView(amount);
            }

            line.setFocusable(true);
            Ui.attachPressFeedback(line, 0.985f);
            line.setOnClickListener(v -> {
                if (entry.state == Ledger.PENDING) confirm(entry);
                else edit(entry);
            });
            list.addView(line);
            if (staggerEnter && index < 8) {
                Ui.animateEnter(line, 40 + index * 22, 10f);
            }
            index++;
        }
        body.addView(list);
        return list;
    }

    private void confirm(Ledger.Entry row) {
        if (dialogOpen) return;
        Dialog dialog = createSheetDialog();
        LinearLayout box = dialogContainer();

        LinearLayout header = Ui.row(this);
        TextView badge = Ui.platformBadge(this, row.platform, 28);
        LinearLayout.LayoutParams bp = (LinearLayout.LayoutParams) badge.getLayoutParams();
        bp.setMarginEnd(dp(10));
        header.addView(badge);
        header.addView(Ui.text(this, row.platform + "付款", 17, Ui.ink(this), true), weighted());
        box.addView(header);

        space(box, 14);
        if (row.cents == null) {
            box.addView(Ui.text(this, "已识别到付款成功", 20, Ui.ink(this), true));
            space(box, 4);
            box.addView(Ui.text(this, row.merchant.isEmpty() ? "填写金额后即可记入本月账本。"
                    : "付给：" + row.merchant + " · 填写金额后即可记入。", 14, Ui.muted(this), false));
        } else {
            TextView amt = Ui.monoText(this, Payment.format(row.cents), 34, Ui.ink(this), true);
            amt.setLetterSpacing(-0.02f);
            box.addView(amt);
            space(box, 4);
            box.addView(Ui.text(this, row.merchant.isEmpty() ? "未识别收款方（点「修改」可补充）" : "付给：" + row.merchant,
                    14, Ui.muted(this), false));
        }
        space(box, 6);
        box.addView(Ui.text(this, TIMESTAMP.format(Instant.ofEpochMilli(row.time)), 12.5f, Ui.mutedLight(this), false));

        final String[] selectedCategory = {row.category};
        space(box, 14);
        box.addView(Ui.text(this, "消费类型", 12.5f, Ui.muted(this), true));
        space(box, 6);
        box.addView(categoryGrid(selectedCategory));

        space(box, 16);
        box.addView(Ui.divider(this));
        space(box, 12);

        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actions.addView(Ui.button(this, "跳过", false, () -> {
            PaymentPrompts.decide(this, row.id, Ledger.SKIPPED);
            dialog.dismiss();
        }));
        if (row.cents == null) {
            actions.addView(Ui.button(this, "稍后", false, () -> {
                PaymentPrompts.showFeedback(this, Ledger.PENDING, null, false);
                dialog.dismiss();
            }));
        } else {
            actions.addView(Ui.button(this, "修改", false, () -> {
                dialog.dismiss();
                getWindow().getDecorView().post(() -> edit(row));
            }));
        }
        TextView primary = Ui.button(this, row.cents == null ? "填写金额" : "记入", true, () -> {
            if (row.cents == null) {
                dialog.dismiss();
                getWindow().getDecorView().post(() -> edit(row));
            } else {
                PaymentPrompts.decide(this, row.id, Ledger.SAVED, selectedCategory[0]);
                dialog.dismiss();
            }
        });
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-2, -2);
        pp.setMarginStart(dp(6));
        actions.addView(primary, pp);
        box.addView(actions);

        dialog.setContentView(box);
        showAnimatedDialog(dialog, box);
    }

    private void edit(Ledger.Entry row) {
        if (dialogOpen) return;
        Dialog dialog = createSheetDialog();
        LinearLayout box = dialogContainer();

        int initialPlatform = 2;
        if (row != null) {
            for (int i = 0; i < PLATFORMS.length; i++) {
                if (PLATFORMS[i].equals(row.platform)) {
                    initialPlatform = i;
                    break;
                }
            }
        }
        final int[] selectedPlatform = {initialPlatform};

        LinearLayout header = Ui.row(this);
        TextView headerBadge = Ui.platformBadge(this, PLATFORMS[selectedPlatform[0]], 28);
        LinearLayout.LayoutParams bp = (LinearLayout.LayoutParams) headerBadge.getLayoutParams();
        bp.setMarginEnd(dp(10));
        header.addView(headerBadge);
        TextView headerTitle = Ui.text(this, row == null ? "补记一笔" : "编辑账单", 18, Ui.ink(this), true);
        header.addView(headerTitle, weighted());
        box.addView(header);
        space(box, 14);

        box.addView(Ui.text(this, "金额（元）", 12.5f, Ui.muted(this), true));
        space(box, 6);
        LinearLayout amountWrap = Ui.row(this);
        amountWrap.setBackground(Ui.outlinedBg(this, Ui.fieldBg(this), Ui.line(this), 1, 14));
        amountWrap.setPadding(dp(14), dp(4), dp(14), dp(4));
        TextView yen = Ui.monoText(this, "¥", 22, Ui.accentText(this), true);
        yen.setPadding(0, 0, dp(6), 0);
        amountWrap.addView(yen);

        EditText amount = new EditText(this);
        amount.setBackground(null);
        amount.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        amount.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        amount.setHint("0.00");
        amount.setHintTextColor(Ui.mutedLight(this));
        amount.setTextColor(Ui.ink(this));
        amount.setTextSize(24);
        amount.setFontFeatureSettings("tnum");
        amount.setSingleLine();
        amount.setPadding(0, dp(8), 0, dp(8));
        if (row != null && row.cents != null) {
            String value = Payment.decimal(row.cents);
            amount.setText(value);
            amount.setSelection(value.length());
        }
        amountWrap.addView(amount, weighted());
        box.addView(amountWrap);

        TextView errorLabel = Ui.text(this, "", 12, Ui.errorInk(this), false);
        errorLabel.setPadding(dp(4), dp(4), 0, 0);
        errorLabel.setVisibility(View.GONE);
        box.addView(errorLabel);

        space(box, 12);
        box.addView(Ui.text(this, "付给谁 / 商户备注", 12.5f, Ui.muted(this), true));
        space(box, 6);
        EditText merchant = new EditText(this);
        merchant.setBackground(Ui.outlinedBg(this, Ui.fieldBg(this), Ui.line(this), 1, 14));
        merchant.setPadding(dp(14), dp(12), dp(14), dp(12));
        merchant.setHint("例如：瑞幸咖啡、美团外卖、张三");
        merchant.setHintTextColor(Ui.mutedLight(this));
        merchant.setTextColor(Ui.ink(this));
        merchant.setTextSize(15);
        merchant.setSingleLine();
        merchant.setFilters(new InputFilter[]{new InputFilter.LengthFilter(80)});
        if (row != null) merchant.setText(row.merchant);
        box.addView(merchant);

        final String[] selectedCategory = {row != null ? row.category : ""};
        space(box, 12);
        box.addView(Ui.text(this, "消费类型", 12.5f, Ui.muted(this), true));
        space(box, 6);
        box.addView(categoryGrid(selectedCategory));

        space(box, 12);
        box.addView(Ui.text(this, "付款方式", 12.5f, Ui.muted(this), true));
        space(box, 6);
        LinearLayout platformRow = Ui.row(this);
        TextView[] pills = new TextView[PLATFORMS.length];
        Runnable refreshPills = () -> {
            String activePlatform = PLATFORMS[selectedPlatform[0]];
            headerBadge.setText(Ui.platformGlyph(activePlatform));
            headerBadge.setTextColor(Ui.platformAccent(this, activePlatform));
            headerBadge.setBackground(Ui.bg(this, Ui.platformSoft(this, activePlatform), 28 / 3));
            for (int i = 0; i < PLATFORMS.length; i++) {
                boolean active = i == selectedPlatform[0];
                pills[i].setTextColor(active ? Ui.onPrimary(this) : Ui.muted(this));
                pills[i].setBackground(Ui.outlinedBg(this,
                        active ? Ui.green(this) : Ui.fieldBg(this),
                        active ? Ui.green(this) : Ui.line(this), 1, 12));
            }
        };
        for (int i = 0; i < PLATFORMS.length; i++) {
            final int idx = i;
            TextView pill = Ui.text(this, PLATFORMS[i], 13.5f, Ui.muted(this), true);
            pill.setGravity(Gravity.CENTER);
            pill.setMinHeight(dp(40));
            Ui.setupButtonBehavior(pill, () -> {
                selectedPlatform[0] = idx;
                refreshPills.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i < PLATFORMS.length - 1) lp.setMarginEnd(dp(8));
            pills[i] = pill;
            platformRow.addView(pill, lp);
        }
        refreshPills.run();
        box.addView(platformRow);

        space(box, 18);
        box.addView(Ui.divider(this));
        space(box, 12);

        LinearLayout actions = Ui.row(this);
        if (row != null && row.state == Ledger.SAVED) {
            TextView revert = Ui.button(this, "撤回待确认", false, () -> {
                ledger.decide(row.id, Ledger.PENDING, null, null);
                dialog.dismiss();
            });
            revert.setTextColor(Ui.muted(this));
            actions.addView(revert);
        }
        actions.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        actions.addView(Ui.button(this, "取消", false, dialog::dismiss));
        TextView confirmBtn = Ui.button(this, row != null && row.state == Ledger.SAVED ? "保存" : "记入", true, () -> {
            Long cents = Payment.money(amount.getText().toString());
            if (cents == null) {
                errorLabel.setText("请输入大于 0 的金额，最多两位小数");
                errorLabel.setVisibility(View.VISIBLE);
                amountWrap.animate().translationX(dp(6)).setDuration(55).withEndAction(() ->
                        amountWrap.animate().translationX(-dp(6)).setDuration(55).withEndAction(() ->
                                amountWrap.animate().translationX(0).setDuration(55).start()).start()).start();
                return;
            }
            String description = merchant.getText().toString().trim();
            String category = selectedCategory[0];
            if (category.isEmpty() && !description.isEmpty()) {
                category = Payment.inferCategory(description, "");
            }
            String chosenPlatform = PLATFORMS[selectedPlatform[0]];
            if (row == null) {
                ledger.receive(new Payment(chosenPlatform, cents, description, category, "",
                        System.currentTimeMillis(), Payment.MANUAL, ""));
                month = YearMonth.now(ZONE);
                ledger.changed();
            } else if (ledger.decide(row.id, Ledger.SAVED, cents, description, category, chosenPlatform)) {
                PaymentPrompts.cancel(this, row.id);
                if (row.state != Ledger.SAVED) PaymentPrompts.showFeedback(this, Ledger.SAVED, cents, false);
            }
            dialog.dismiss();
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.setMarginStart(dp(6));
        actions.addView(confirmBtn, cp);
        box.addView(actions);

        ScrollView sheetScroll = new ScrollView(this);
        sheetScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        sheetScroll.addView(box);
        dialog.setContentView(sheetScroll);
        showAnimatedDialog(dialog, box);
        amount.requestFocus();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    private LinearLayout categoryGrid(String[] selectedCategory) {
        LinearLayout grid = Ui.column(this);
        TextView[] pills = new TextView[Payment.CATEGORIES.length];
        Runnable refresh = () -> {
            for (int i = 0; i < Payment.CATEGORIES.length; i++) {
                boolean active = Payment.CATEGORIES[i].equals(selectedCategory[0]);
                pills[i].setTextColor(active ? Ui.onPrimary(this) : Ui.muted(this));
                pills[i].setBackground(Ui.outlinedBg(this,
                        active ? Ui.green(this) : Ui.fieldBg(this),
                        active ? Ui.green(this) : Ui.line(this), 1, 10));
            }
        };
        int columns = 5;
        for (int start = 0; start < Payment.CATEGORIES.length; start += columns) {
            LinearLayout row = Ui.row(this);
            if (start > 0) {
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.topMargin = dp(6);
                row.setLayoutParams(rp);
            }
            for (int c = 0; c < columns; c++) {
                int idx = start + c;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                if (c < columns - 1) lp.setMarginEnd(dp(6));
                if (idx < Payment.CATEGORIES.length) {
                    final String cat = Payment.CATEGORIES[idx];
                    TextView pill = Ui.text(this, cat, 12.5f, Ui.muted(this), true);
                    pill.setGravity(Gravity.CENTER);
                    pill.setMinHeight(dp(34));
                    Ui.setupButtonBehavior(pill, () -> {
                        selectedCategory[0] = cat.equals(selectedCategory[0]) ? "" : cat;
                        refresh.run();
                    });
                    pills[idx] = pill;
                    row.addView(pill, lp);
                } else {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
                }
            }
            grid.addView(row);
        }
        refresh.run();
        return grid;
    }

    private Dialog createSheetDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        return dialog;
    }

    private LinearLayout dialogContainer() {
        LinearLayout box = Ui.column(this);
        box.setBackground(Ui.outlinedBg(this, Ui.paper(this), Ui.line(this), 1, 24));
        box.setElevation(Ui.dpF(this, 12f));
        box.setPadding(dp(22), dp(20), dp(22), dp(16));
        return box;
    }

    private void showAnimatedDialog(Dialog dialog, View content) {
        dialogOpen = true;
        dialog.setOnDismissListener(d -> dialogOpen = false);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(36), dp(420)), -2);
        }
        content.setAlpha(0f);
        content.setScaleX(0.94f);
        content.setScaleY(0.94f);
        content.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(200)
                .setInterpolator(Ui.EASE_SPRING)
                .start();
    }

    private void showDialog(AlertDialog dialog) {
        dialogOpen = true;
        dialog.setOnDismissListener(d -> dialogOpen = false);
        dialog.show();
    }

    private void renderSettings(LinearLayout body, boolean staggerEnter) {
        toolbar(body, "设置", null, null, null);

        sectionLabel(body, "识别与权限");
        LinearLayout settings = card(16);
        boolean backgroundEnabled = BackgroundPaymentService.enabled(this);
        setting(settings, "后台保持运行", "开启后显示常驻通知，手机重启后恢复后台服务。",
                backgroundEnabled ? "● 运行中" : "开启", backgroundEnabled, () -> {
                    if (!BackgroundPaymentService.setEnabled(this, !backgroundEnabled)) {
                        Toast.makeText(this, "后台服务暂未启动，请重新打开账本重试", Toast.LENGTH_LONG).show();
                    }
                    render(0, false);
                });
        boolean screenOn = screenEnabled();
        boolean screenLive = screenOn && screenConnected();
        setting(settings, "付款页面识别",
                screenOn && !screenLive
                        ? "系统已断开无障碍服务，请进入系统设置关闭再重新开启。"
                        : "读取支付宝和微信付款结果页上可访问的文字，并弹出记账框。",
                screenLive ? "● 运行中" : screenOn ? "已断开" : "去开启", screenLive,
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        boolean batteryExempt = ignoringBatteryOptimizations();
        setting(settings, "防后台被系统回收", "允许随手账本不受电池优化限制，避免无障碍服务静默掉线。",
                batteryExempt ? "● 已放行" : "去设置", batteryExempt,
                () -> startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
        boolean listenerOn = listenerEnabled();
        boolean listenerLive = listenerOn && PaymentNotifications.connected;
        setting(settings, "付款通知识别",
                "与页面识别同时开启：跳过结果页、免密/自动扣款时从系统通知兜底，重复自动合并。",
                listenerLive ? "● 运行中" : listenerOn ? "重连中" : "去开启", listenerLive,
                () -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        boolean notifOn = PaymentPrompts.notificationsEnabled(this);
        setting(settings, "账本提醒", "付款弹框无法显示时，在通知栏留下提醒。",
                notifOn ? "● 已开启" : "去开启", notifOn, this::enableNotifications);
        if (Build.VERSION.SDK_INT >= 34) {
            boolean ocrOn = PaymentOcr.autoEnabled(this);
            setting(settings, "微信画面识别", "本机识别微信收银台里的付款成功画面。",
                    ocrOn ? "● 已开启" : "开启", ocrOn, this::toggleWechatOcr);
        }
        if (Build.VERSION.SDK_INT >= 35) {
            boolean usageOn = WechatCheckout.hasUsageAccess(this);
            setting(settings, "微信收银台检测", "用系统的使用情况权限识别微信收银台何时打开。",
                    usageOn ? "● 已授权" : "去授权", usageOn, this::requestCheckoutAccess);
        }
        body.addView(settings);
        if (staggerEnter) Ui.animateEnter(settings, 0, 12f);

        space(body, 18);
        sectionLabel(body, "工具与数据");
        LinearLayout tools = card(16);
        toolSetting(tools, "导入个人账单", "选择解压后的支付宝 CSV 或微信 XLSX。新增支出进入待确认。",
                importing ? "导入中…" : "选择文件", this::selectBill);
        toolSetting(tools, "补识别微信付款", "打开刚才那笔微信账单详情，把漏掉的付款加入待确认。",
                "去微信", this::recoverWechat);
        toolSetting(tools, "查看提示示例", "用一笔示例付款体验确认流程。",
                "预览", this::preview);
        body.addView(tools);
        if (staggerEnter) Ui.animateEnter(tools, 45, 12f);

        space(body, 14);
        TextView privateNote = Ui.text(this, "账本数据只保存在这台手机，不上传任何服务器。", 12.5f, Ui.mutedLight(this), false);
        privateNote.setGravity(Gravity.CENTER);
        body.addView(privateNote);
    }

    private void sectionLabel(LinearLayout body, String title) {
        TextView label = Ui.text(this, title, 12.5f, Ui.mutedLight(this), true);
        label.setPadding(dp(6), 0, 0, dp(8));
        body.addView(label);
    }

    private void recoverWechat() {
        PaymentScreen screen = PaymentScreen.connected;
        if (screen == null) {
            Toast.makeText(this, "请先开启付款页面识别", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent wechat = getPackageManager().getLaunchIntentForPackage("com.tencent.mm");
        if (wechat == null) {
            Toast.makeText(this, "找不到微信", Toast.LENGTH_SHORT).show();
            return;
        }
        showDialog(new AlertDialog.Builder(this).setTitle("补识别微信付款")
                .setMessage("打开 微信 → 我 → 服务 → 钱包 → 账单，点进要补记的那一笔，再点右下角「识别这笔」。画面仅在本机识别，用完即丢弃。")
                .setNegativeButton("取消", null).setPositiveButton("打开微信", (d, which) -> {
                    screen.startReceiptLookup();
                    startActivity(wechat);
                }).create());
    }

    private void toggleWechatOcr() {
        boolean enabled = PaymentOcr.autoEnabled(this);
        showDialog(new AlertDialog.Builder(this).setTitle("微信画面识别")
                .setMessage(enabled ? "关闭后仍可从微信通知、可读取的页面文字和账单导入记账。"
                        : "微信收银台不提供可读取文字时，账本会短暂读取收银及结果窗口的画面，在手机上识别付款成功和金额。画面用完即丢弃。")
                .setNegativeButton("取消", null).setPositiveButton(enabled ? "关闭" : "开启", (d, which) -> {
                    PaymentOcr.setAutoEnabled(this, !enabled);
                    render(0, false);
                    if (!enabled && Build.VERSION.SDK_INT >= 35 && !WechatCheckout.hasUsageAccess(this)) {
                        getWindow().getDecorView().post(this::requestCheckoutAccess);
                    }
                }).create());
    }

    private void requestCheckoutAccess() {
        showDialog(new AlertDialog.Builder(this).setTitle("微信收银台检测")
                .setMessage("微信有时不提供收银台的页面内容。授权后，账本只查询微信最近打开的窗口，用于识别收银台，查询结果不保存。")
                .setNegativeButton("取消", null)
                .setPositiveButton("去系统设置", (d, which) ->
                        startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
                                .setData(Uri.parse("package:" + getPackageName())))).create());
    }

    private void preview() {
        PaymentScreen screen = PaymentScreen.connected;
        if (screen != null && screen.preview()) return;
        Dialog dialog = createSheetDialog();
        PaymentCard sample = PaymentCard.preview(this, dialog::dismiss);
        dialog.setContentView(sample);
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            window.setLayout(Math.min(getResources().getDisplayMetrics().widthPixels - dp(32), dp(420)), -2);
            WindowManager.LayoutParams parameters = window.getAttributes();
            parameters.y = dp(16);
            window.setAttributes(parameters);
        }
        sample.animateIn();
    }

    private void setting(LinearLayout list, String name, String hint, String action, boolean active, Runnable run) {
        if (list.getChildCount() > 0) list.addView(Ui.divider(this));
        LinearLayout line = Ui.row(this);
        line.setPadding(0, dp(12), 0, dp(12));
        LinearLayout copy = Ui.column(this);
        copy.setPadding(0, 0, dp(12), 0);
        copy.addView(Ui.text(this, name, 15.5f, Ui.ink(this), true));
        TextView description = Ui.text(this, hint, 12.5f, Ui.muted(this), false);
        description.setPadding(0, dp(3), 0, 0);
        copy.addView(description);
        line.addView(copy, weighted());
        TextView pill = Ui.pillButton(this, action,
                active ? Ui.statusOnBg(this) : Ui.paper(this),
                active ? Ui.statusOnInk(this) : Ui.accentText(this),
                active ? Color.TRANSPARENT : Ui.line(this),
                run);
        line.addView(pill);
        list.addView(line);
    }

    private void toolSetting(LinearLayout list, String name, String hint, String action, Runnable run) {
        if (list.getChildCount() > 0) list.addView(Ui.divider(this));
        LinearLayout line = Ui.row(this);
        line.setPadding(0, dp(12), 0, dp(12));
        LinearLayout copy = Ui.column(this);
        copy.setPadding(0, 0, dp(12), 0);
        copy.addView(Ui.text(this, name, 15.5f, Ui.ink(this), true));
        TextView description = Ui.text(this, hint, 12.5f, Ui.muted(this), false);
        description.setPadding(0, dp(3), 0, 0);
        copy.addView(description);
        line.addView(copy, weighted());
        line.addView(Ui.pillButton(this, action, Ui.soft(this), Ui.accentText(this), Color.TRANSPARENT, run));
        list.addView(line);
    }

    private boolean screenEnabled() {
        return PaymentScreen.permissionEnabled(this);
    }

    private boolean screenConnected() {
        return PaymentScreen.connected != null;
    }

    private boolean ignoringBatteryOptimizations() {
        android.os.PowerManager pm = getSystemService(android.os.PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    private boolean listenerEnabled() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        return manager.isNotificationListenerAccessGranted(new ComponentName(this, PaymentNotifications.class));
    }

    private void enableNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED && (shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)
                || !getPreferences(0).getBoolean("notification_asked", false))) {
            getPreferences(0).edit().putBoolean("notification_asked", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ALLOW_NOTIFICATIONS);
        } else {
            startActivity(new Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName())
                    .putExtra(Settings.EXTRA_CHANNEL_ID, PaymentPrompts.CHANNEL));
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == ALLOW_NOTIFICATIONS) render(0, false);
    }

    private void selectBill() {
        if (importing) return;
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        startActivityForResult(pick, PICK_BILL);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_BILL || result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        importing = true;
        render(0, false);
        IMPORTER.execute(() -> {
            String resultText;
            int added = 0;
            try (InputStream file = getContentResolver().openInputStream(uri)) {
                if (file == null) throw new java.io.IOException("无法打开账单文件");
                added = ledger.importAll(BillImport.read(file));
                resultText = added == 0 ? "没有新增的待确认支出" : "已新增 " + added + " 笔待确认支出";
            } catch (Exception e) {
                resultText = "导入失败。请选择解压后的个人对账 CSV 或 XLSX。";
            }
            String message = resultText;
            int count = added;
            runOnUiThread(() -> {
                importing = false;
                ledger.changed();
                Toast.makeText(getApplicationContext(), message, Toast.LENGTH_LONG).show();
                if (!isDestroyed() && count > 0) navigate("pending");
            });
        });
    }

    private LinearLayout card(int padding) {
        LinearLayout card = Ui.column(this);
        card.setBackground(Ui.outlinedBg(this, Ui.paper(this), Ui.line(this), 1, 20));
        card.setElevation(Ui.dpF(this, Ui.isDark(this) ? 0f : 1.5f));
        card.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        return card;
    }

    private LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private void space(LinearLayout view, int height) {
        view.addView(new View(this), new LinearLayout.LayoutParams(1, dp(height)));
    }
}
