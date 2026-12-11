package cn.local.pocketledger;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.math.BigDecimal;
import java.math.RoundingMode;

final class TrendChartView extends View {
    private final String[] labels;
    private final long[] values;
    private final long maxVal;
    private final long avgVal;
    private final int peakIndex;
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint avgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private float progress = 1f;

    TrendChartView(Context context, String[] labels, long[] values, long avgVal) {
        super(context);
        this.labels = labels;
        this.values = values;
        this.avgVal = avgVal;
        long max = 0;
        int peak = -1;
        for (int i = 0; i < values.length; i++) {
            if (values[i] > max) {
                max = values[i];
                peak = i;
            }
        }
        this.maxVal = max;
        this.peakIndex = peak;

        trackPaint.setColor(Ui.soft(context));
        avgPaint.setColor(Ui.isDark(context) ? 0x5567c99e : 0x55275749);
        avgPaint.setStyle(Paint.Style.STROKE);
        avgPaint.setStrokeWidth(Ui.dpF(context, 1.2f));
        avgPaint.setPathEffect(new DashPathEffect(new float[]{Ui.dpF(context, 5f), Ui.dpF(context, 4f)}, 0));

        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setTextSize(Ui.dpF(context, 11.5f));
        labelPaint.setColor(Ui.muted(context));

        valuePaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setTextSize(Ui.dpF(context, 10.5f));
        valuePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    void animateBars() {
        progress = 0f;
        ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(420);
        animator.setInterpolator(Ui.EASE_OUT);
        animator.addUpdateListener(anim -> {
            progress = (float) anim.getAnimatedValue();
            invalidate();
        });
        animator.start();
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        setMeasuredDimension(width, Ui.dp(getContext(), 178));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (labels.length == 0) return;
        Context c = getContext();
        float width = getWidth();
        float height = getHeight();
        float topPad = Ui.dpF(c, 26f);
        float bottomPad = Ui.dpF(c, 28f);
        float chartBottom = height - bottomPad;
        float chartHeight = Math.max(1f, chartBottom - topPad);
        float slot = width / labels.length;
        float barWidth = Math.min(slot * 0.48f, Ui.dpF(c, 28f));
        float radius = Ui.dpF(c, 7f);

        int normalBar = Ui.isDark(c) ? 0xff2b5949 : 0xff9dc4b4;
        int peakBar = Ui.isDark(c) ? 0xff52b788 : Ui.green(c);
        int textPeak = Ui.accentText(c);
        int textNormal = Ui.muted(c);

        // Dashed average guide line when there is spending
        if (maxVal > 0 && avgVal > 0 && avgVal <= maxVal) {
            float avgY = chartBottom - chartHeight * ((float) avgVal / maxVal);
            canvas.drawLine(Ui.dpF(c, 4f), avgY, width - Ui.dpF(c, 4f), avgY, avgPaint);
        }

        for (int i = 0; i < labels.length; i++) {
            float cx = slot * i + slot * 0.5f;
            float left = cx - barWidth * 0.5f;
            float right = cx + barWidth * 0.5f;

            // Subtle background track
            rect.set(left, topPad, right, chartBottom);
            canvas.drawRoundRect(rect, radius, radius, trackPaint);

            long val = values[i];
            if (val > 0 && maxVal > 0) {
                float rawH = chartHeight * ((float) val / maxVal) * progress;
                float barH = Math.max(Ui.dpF(c, 5f), rawH);
                float top = chartBottom - barH;
                boolean isPeak = i == peakIndex;
                barPaint.setColor(isPeak ? peakBar : normalBar);
                rect.set(left, top, right, chartBottom);
                canvas.drawRoundRect(rect, radius, radius, barPaint);

                if (progress > 0.7f) {
                    valuePaint.setColor(isPeak ? textPeak : textNormal);
                    valuePaint.setAlpha(Math.round(255 * Math.min(1f, (progress - 0.7f) / 0.3f)));
                    canvas.drawText(compactMoney(val), cx, top - Ui.dpF(c, 6f), valuePaint);
                }
            }

            labelPaint.setColor(i == peakIndex && maxVal > 0 ? Ui.ink(c) : Ui.muted(c));
            labelPaint.setTypeface(i == peakIndex && maxVal > 0
                    ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT);
            canvas.drawText(labels[i], cx, height - Ui.dpF(c, 8f), labelPaint);
        }
    }

    private static String compactMoney(long cents) {
        if (cents >= 100_000_00L) {
            return BigDecimal.valueOf(cents, 2).divide(BigDecimal.valueOf(10000), 1, RoundingMode.HALF_UP) + "万";
        }
        if (cents >= 100_00L) {
            return String.valueOf(Math.round(cents / 100.0));
        }
        if (cents % 100 == 0) {
            return String.valueOf(cents / 100);
        }
        return BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString();
    }
}
