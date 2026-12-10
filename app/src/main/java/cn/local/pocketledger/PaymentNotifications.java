package cn.local.pocketledger;

import android.app.Notification;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class PaymentNotifications extends NotificationListenerService {
    static boolean connected;

    @Override public void onListenerConnected() {
        connected = true;
        BackgroundPaymentService.paymentConnectionsChanged();
        long now = System.currentTimeMillis();
        StatusBarNotification[] active = getActiveNotifications();
        if (active == null) return;
        for (StatusBarNotification notification : active) {
            if (now - notification.getPostTime() <= 15 * 60_000) onNotificationPosted(notification);
        }
    }

    @Override public void onListenerDisconnected() {
        connected = false;
        BackgroundPaymentService.paymentConnectionsChanged();
    }

    @Override public void onDestroy() {
        connected = false;
        BackgroundPaymentService.paymentConnectionsChanged();
        super.onDestroy();
    }

    @Override public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            handleNotification(sbn);
        } catch (RuntimeException exception) {
            Log.w("PocketLedgerNotice", "Notification handling failed", exception);
        }
    }

    private void handleNotification(StatusBarNotification sbn) {
        String platform = Payment.platform(sbn.getPackageName());
        if (platform == null) return;
        Notification notification = sbn.getNotification();
        if (notification == null || (notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle extras = notification.extras;
        if (extras == null) return;

        String title = Payment.normalize(String.valueOf(extras.getCharSequence(Notification.EXTRA_TITLE, "")));
        CharSequence bigTitle = extras.getCharSequence(Notification.EXTRA_TITLE_BIG);
        if (title.isEmpty() && bigTitle != null) title = Payment.normalize(bigTitle.toString());

        Set<String> pieces = new LinkedHashSet<>();
        for (String key : new String[]{Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT,
                Notification.EXTRA_SUB_TEXT, Notification.EXTRA_SUMMARY_TEXT, Notification.EXTRA_INFO_TEXT}) {
            CharSequence text = extras.getCharSequence(key);
            if (text != null) {
                String clean = Payment.normalize(text.toString());
                if (!clean.isEmpty()) pieces.add(clean);
            }
        }
        CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
        if (lines != null) {
            for (CharSequence line : lines) {
                if (line != null) {
                    String clean = Payment.normalize(line.toString());
                    if (!clean.isEmpty()) pieces.add(clean);
                }
            }
        }
        if (notification.tickerText != null) {
            String ticker = Payment.normalize(notification.tickerText.toString());
            if (!ticker.isEmpty()) pieces.add(ticker);
        }

        long time = sbn.getPostTime();
        if (Payment.WECHAT.equals(platform)) {
            CharSequence conversation = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE);
            if (conversation != null && Payment.wechatSender(conversation.toString())) {
                title = Payment.normalize(conversation.toString());
            }
            Parcelable[] bundled = extras.getParcelableArray(Notification.EXTRA_MESSAGES);
            if (bundled != null && bundled.length > 0) {
                List<Notification.MessagingStyle.Message> messages =
                        Notification.MessagingStyle.Message.getMessagesFromBundleArray(bundled);
                long now = System.currentTimeMillis();
                // Scan newest-first so a recent friend message doesn't mask a WeChat Pay message in the same bundle.
                for (int i = messages.size() - 1; i >= 0; i--) {
                    Notification.MessagingStyle.Message message = messages.get(i);
                    long msgTime = message.getTimestamp() > 0 ? message.getTimestamp() : time;
                    if (now - msgTime > 5 * 60_000) continue;
                    CharSequence sender = message.getSender();
                    CharSequence msgText = message.getText();
                    String senderStr = sender == null ? "" : Payment.normalize(sender.toString());
                    String textStr = msgText == null ? "" : Payment.normalize(msgText.toString());
                    if (textStr.isEmpty()) continue;
                    boolean fromPay = Payment.wechatSender(senderStr) || Payment.wechatSender(title)
                            || textStr.startsWith("微信支付") || textStr.contains("微信支付凭证");
                    if (fromPay) {
                        if (Payment.wechatSender(senderStr)) title = senderStr;
                        pieces.clear();
                        pieces.add(textStr);
                        time = msgTime;
                        break;
                    }
                }
            }
        }
        if (pieces.isEmpty()) return;
        String body = String.join("\n", pieces);
        String signal = Payment.digest("notice:" + sbn.getKey() + ":" + time + ":" + body);
        Payment payment = Payment.detect(platform, title, body, "", time, Payment.NOTICE, signal);
        if (payment != null) {
            Ledger.Result result = PaymentPrompts.receive(this, payment);
            Log.d("PocketLedgerNotice", "Matched " + platform + "; new=" + result.fresh
                    + ", enriched=" + result.enriched + ", amount=" + (payment.cents != null)
                    + ", merchant=" + !payment.merchant.isEmpty());
        }
    }
}
