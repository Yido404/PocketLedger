package cn.local.pocketledger;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Payment {
    static final String ALIPAY = "支付宝";
    static final String ALIPAY_PACKAGE = "com.eg.android.AlipayGphone";
    static final String WECHAT = "微信支付";
    static final String OTHER = "其他";
    static final int SCREEN = 1, NOTICE = 2, IMPORT = 4, MANUAL = 8, DEMO = 16, RECEIPT = 32, CHECKOUT = 64;
    static final String[] CATEGORIES = {"餐饮", "购物", "交通", "日用", "娱乐", "转账", "缴费", "医疗", "其他"};
    static final String[] QUICK_CATEGORIES = {"餐饮", "购物", "交通", "日用", "转账", "其他"};

    private static final String COMPLETED = "支付成功|付款成功|支付完成|付款完成|交易完成|转账成功|红包发送成功|红包已发送|扣款成功|扣费成功|交易成功";
    private static final String NUMBER = "([0-9]{1,9}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?)(?![0-9.,])";
    private static final Pattern LABELED = Pattern.compile(
            "(?:实付金额|实际支付|付款金额|支付金额|消费金额|扣款金额|扣费金额|转账金额|实付|成功支付|成功付款|付款成功|支付成功|已支付|已付款|已扣款|已扣费|完成支付|免密支付|免密扣款|自动扣款|自动扣费|消费了|支付了|付款了|支出|消费|付款|支付|扣款|扣费|转账|扣款成功)"
                    + "[：:\\s]*([¥￥]?)\\s*" + NUMBER + "(\\s*元)?");
    private static final Pattern CURRENCY = Pattern.compile(
            "[¥￥]\\s*" + NUMBER + "|" + NUMBER + "\\s*元");
    private static final Pattern AMOUNT_FIELD = Pattern.compile(
            "(?:实付金额|实际支付|付款金额|支付金额|消费金额|扣款金额|扣费金额|转账金额)[：:\\s]+[¥￥]?\\s*" + NUMBER);
    private static final Pattern POSITIVE_INPUT = Pattern.compile("[0-9]{1,9}(?:\\.[0-9]{1,2})?");
    private static final Pattern SUCCESS = Pattern.compile(COMPLETED
            + "|已成功(?:付款|支付|扣款|扣费|转账)|(?:你|您)已(?:付款|支付|扣款|消费|向[^\\r\\n]{1,30}?(?:付款|支付|转账))|(?:向|给)[^\\r\\n]{1,30}?(?:付款|支付|转账)[¥￥]?\\s*[0-9]"
            + "|(?:在)[^\\r\\n]{1,30}?(?:消费|付款|支付)(?:了)?[¥￥]?\\s*[0-9]"
            + "|已付款|已支付|已扣款|已扣费|完成支付|成功支付|成功付款|免密(?:支付|扣款|扣费)|自动(?:扣款|扣费)|[微]信支付凭证|支付宝付款凭证|支出提醒|付款提醒|扣款通知|消费提醒|动账通知"
            + "|(?:支出|消费|付款|支付|扣款|扣费)(?:了)?\\s*(?:[¥￥]\\s*" + NUMBER + "|" + NUMBER + "\\s*元)");
    private static final Pattern EXCLUDE = Pattern.compile(
            "退款|已撤销|已关闭|撤销成功|付款失败|支付失败|扣款失败|未支付|待付款|待支付|待你确认收款|请你确认收款|点击收款|提现|充值成功|转入成功|到账通知|收款成功|收款到账|成功收款|已收款|收钱到账|收入金额|向你转账|给你转账|发来一个红包|付款码已开启|验证码|账单已出|还款提醒|额度提升|领红包|抽奖|优惠券|立减金|消费券|代金券|体验金|待领取");
    private static final Pattern ORDER = Pattern.compile(
            "(?:支付宝交易号|微信支付单号|微信支付订单号|微信支付交易号|交易单号|交易订单号|交易号)[：:\\s]*([0-9]{15,40})(?![0-9])");
    private static final Pattern MERCHANT = Pattern.compile(
            "(?:商户名称|商户全称|商家名称|收款方|收款人|收款商户|交易对方|对方名称|商品说明|商品名称|付款给|转账给)[：:\\s]*([^\\r\\n]{1,45})");
    private static final Pattern TRANSFER_RECIPIENT = Pattern.compile(
            "(?:待|等待)([^\\r\\n]{1,35}?)确认收款|已存入([^\\r\\n]{1,35}?)的?零钱");
    private static final Pattern PAYEE_PHRASE = Pattern.compile(
            "(?:(?:向|给)([^，,。！？!\\r\\n¥0-9]{1,30}?)(?:成功)?(?:付款|支付|转账|发(?:了)?红包)|"
                    + "在([^，,。！？!\\r\\n¥0-9]{1,30}?)(?:成功)?(?:消费|付款|支付|下单))");
    private static final Pattern TRAILING_MONEY = Pattern.compile(
            "(?:\\s*(?:[¥￥]\\s*[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元?|[0-9]+(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元)|\\s+[0-9]+(?:,[0-9]{3})*\\.[0-9]{2})+$");
    private static final Pattern NOISE_LINE = Pattern.compile(
            "^(?:支付宝|微信|微信支付|微信支付凭证|支付宝付款凭证|付款凭证|支付凭证|"
                    + "(?:支付宝|微信)?(?:" + COMPLETED + ")[!！。]?|"
                    + "完成|返回|返回上一页|关闭页面|向上导航|查看账单|账单详情|订单详情|交易详情|查看详情|返回(?:商家|商户|小程序|应用)(?:页面)?|"
                    + "付款方式|交易方式|支付方式|扣款方式|收款方|收款人|商户名称|商户全称|商家名称|交易对方|商品|商品说明|当前状态|支付时间|付款时间|交易时间|交易单号|商户单号|"
                    + "零钱|零钱通|余额|余额宝|花呗|借呗|亲属卡|亲情卡|信用卡|储蓄卡|先用后付|免密支付|自动扣款|组合支付|小荷包|"
                    + "优惠|立减|随机立减|支付有礼|摇优惠|领积分|积分|蚂蚁积分|蚂蚁森林|蚂蚁庄园|笔笔攒|消费金|金币|红包|满减|代金券|优惠券|"
                    + "商家服务|联系商家|对订单有疑惑|投诉|全部|更多|关闭|确定|取消|分享|客服|帮助|搜索|扫一扫|付钱|收钱|收付款|付款码|账单|明细|去看看|去领取|去评价|评价|立即评价|立即查看|立即领取|免费领|推荐|广告|开发票|电子发票|摇一摇|笔笔返|返红包|领红包|支付宝会员|会员积分|安全保障|已扣款)$");
    private static final Pattern ACCESSIBILITY_CHROME = Pattern.compile(
            ".*(?:按钮|图标|图片|头像|开关|提示|链接|弹窗|背景图)$|^(?:已|共|立)?(?:优惠|省|减免).*|^使用.*(?:付款|支付).*|^本次(?:支付|消费|付款).*|^由支付宝.*");
    private static final Pattern BANK_CARD_LINE = Pattern.compile(
            ".*(?:银行|信用社|农商行)(?:储蓄卡|信用卡|借记卡)?(?:\\(\\d{4}\\)|（\\d{4}）|\\d{4})?.*");
    private static final Pattern AMOUNT_ONLY_LINE = Pattern.compile(
            "^[-−+]?\\s*[¥￥]?\\s*[0-9]{1,9}(?:,[0-9]{3})*(?:\\.[0-9]{1,2})?\\s*元?$");
    private static final Pattern DATE_ONLY_LINE = Pattern.compile(
            "^[0-9]{4}[-年/.][0-9]{1,2}[-月/.][0-9]{1,2}.*$|^[0-9]{1,2}:[0-9]{2}(?::[0-9]{2})?$");
    private static final Pattern HAS_LETTER_OR_HAN = Pattern.compile("[\\p{IsHan}A-Za-z]");
    private static final Pattern SCREEN_TITLE = Pattern.compile("(?m)^\\h*(?:支付宝|微信)?(?:" + COMPLETED
            + ")[!！。]?\\h*(?:(?:[¥: ]\\h*|(?=[0-9]))" + NUMBER + "(?:\\h*元)?)?\\h*$");
    private static final Pattern COMPLETE_BUTTON = Pattern.compile(
            "(?m)^\\h*(?:完成|查看账单|返回(?:商家|商户|小程序|应用)(?:页面)?)\\h*$");
    private static final Pattern ALIPAY_SUCCESS_AMOUNT = Pattern.compile(
            "(?m)^\\h*(?:支付成功|付款成功|支付完成)\\h*[:：]?\\h*¥\\h*" + NUMBER + "\\h*$");
    private static final Pattern WECHAT_SENDER = Pattern.compile(
            "(?:\\[[0-9]+条\\])?\\s*(?:微信支付|微信团队·微信支付|微信支付服务|微信收付款)(?:凭证|[：: ].*)?");
    private static final Pattern WECHAT_APP_TITLE = Pattern.compile("微信(?:\\([0-9]+条(?:新)?消息\\))?");
    private static final Pattern WECHAT_BODY_SENDER = Pattern.compile("(?m)^\\s*(?:\\[[0-9]+条\\]\\s*)?微信支付(?:服务)?[：:]");
    private static final Pattern RECEIPT_DATE = Pattern.compile(
            "(?:支付时间|付款时间|交易时间)[：:\\s]*(\\d{4})[-年/.](\\d{1,2})[-月/.](\\d{1,2})日?\\s+(\\d{1,2}:\\d{2}(?::\\d{2})?)");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("uuuu/M/d H:mm[:ss]");
    private static final Pattern DEBIT = Pattern.compile("(?m)^\\h*[-−]\\h*¥?\\h*" + NUMBER + "(?:\\h*元)?\\h*$");
    private static final Pattern PAYMENT_ROUTE = Pattern.compile(
            "wallet|payui|payresult|paymentresult|payactivity|cashier|transfer|remittance|luckymoney|payee|qrcodepay|paysuccess|uipagefragmentactivity|offlinecoinpurse|collect|h5activity|nebulamultiactivity|appbrandui|mmwebviewui");

    private static final Pattern CAT_TRANSFER = Pattern.compile(
            "转账|红包|群收款|AA收款|亲属卡|亲情卡|二维码收款|转给|确认收款|已存入.{1,20}零钱");
    private static final Pattern CAT_FOOD = Pattern.compile(
            "美团|饿了么|外卖|餐|饭|面馆|拉面|米粉|米线|螺蛳粉|饺子|混沌|馄饨|粥|烧烤|火锅|麻辣烫|炸鸡|汉堡|披萨|寿司|日料|烤肉|小吃|食堂|烘焙|面包|蛋糕|甜品|奶茶|茶饮|咖啡|瑞幸|星巴克|库迪|喜茶|奈雪|霸王茶姬|蜜雪|古茗|茶百道|一点点|沪上阿姨|麦当劳|肯德基|必胜客|汉堡王|塔斯汀|华莱士|海底捞|沙县|杨国福|张亮|绝味|周黑鸭|良品铺子|三只松鼠|水果|生鲜|菜场|买菜|叮咚|盒马|朴朴|酒楼|茶楼|早餐|午餐|晚餐|夜宵|饮品|零食");
    private static final Pattern CAT_TRANSPORT = Pattern.compile(
            "滴滴|高德|打车|快车|专车|顺风车|出租车|网约车|哈啰|美团单车|青桔|共享单车|地铁|公交|乘车码|通卡|一卡通|铁路|12306|火车|高铁|航空|机票|携程|去哪儿|飞猪|同程|加油|石化|石油|壳牌|充电桩|特来电|星星充电|停车|ETC|高速|出行");
    private static final Pattern CAT_SHOPPING = Pattern.compile(
            "淘宝|天猫|京东|拼多多|抖音|快手|小红书|唯品会|得物|闲鱼|亚马逊|超市|便利店|7-11|711|罗森|全家|美宜佳|红旗连锁|沃尔玛|山姆|大润发|永辉|华润万家|物美|屈臣氏|名创优品|无印良品|优衣库|ZARA|迪卡侬|Apple|华为|小米|OPPO|服饰|百货|商城|商店|旗舰店|专卖店|购物");
    private static final Pattern CAT_BILLS = Pattern.compile(
            "电费|水费|燃气|暖气|宽带|话费|流量|中国移动|中国联通|中国电信|广电|物业|房租|房贷|社保|医保|水电煤|生活缴费");
    private static final Pattern CAT_ENTERTAINMENT = Pattern.compile(
            "电影|影院|影城|猫眼|淘票票|KTV|ktv|网吧|台球|剧本杀|密室|游乐|门票|景点|公园|酒店|民宿|腾讯视频|爱奇艺|优酷|哔哩哔哩|B站|芒果TV|网易云|QQ音乐|酷狗|喜马拉雅|知乎|微信读书|Steam|PlayStation|Nintendo|游戏|米哈游|会员");
    private static final Pattern CAT_MEDICAL = Pattern.compile(
            "医院|诊所|卫生院|药房|药店|大药房|口腔|牙科|眼科|体检|挂号|医疗|保健");
    private static final Pattern CAT_DAILY = Pattern.compile(
            "理发|美发|美容|洗衣|干洗|家政|保洁|快递|顺丰|中通|圆通|韵达|申通|极兔|菜鸟|丰巢|驿站|五金|打印|复印|文具|书店|宠物|洗车|健身|运动");

    final String platform;
    final Long cents;
    final String merchant;
    final String category;
    final String order;
    final long time;
    final int source;
    final String signal;

    Payment(String platform, Long cents, String merchant, String order, long time, int source, String signal) {
        this(platform, cents, merchant, inferCategory(merchant, ""), order, time, source, signal);
    }

    Payment(String platform, Long cents, String merchant, String category, String order, long time, int source, String signal) {
        this.platform = platform;
        this.cents = cents;
        this.merchant = merchant == null ? "" : merchant;
        this.category = category == null ? "" : category;
        this.order = order == null ? "" : order;
        this.time = time;
        this.source = source;
        this.signal = signal == null ? "" : signal;
    }

    static String platform(String packageName) {
        if ("com.tencent.mm".equals(packageName)) return WECHAT;
        if (ALIPAY_PACKAGE.equals(packageName)) return ALIPAY;
        return null;
    }

    static boolean paymentRoute(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return PAYMENT_ROUTE.matcher(lower).find() && !lower.contains("bill") && !lower.contains("detail");
    }

    static boolean resultRoute(String name) {
        if (name == null) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("payresult") || lower.contains("paymentresult")
                || lower.contains("paysuccess") || lower.contains("remittanceresult");
    }

    static boolean wechatRemittanceCheckout(String name) {
        return name != null && (name.contains("Remittance") || name.contains("LuckyMoney"));
    }

    static boolean alipayCashierRoute(String name) {
        return "com.alipay.android.msp.ui.views.MspContainerActivity".equals(name);
    }

    static Payment alipayResult(String header, String details, boolean hasCompletion, boolean knownCashier, long time, String signal) {
        header = normalize(header);
        details = normalize(details);
        String combinedText = details.isEmpty() ? header : header + "\n" + details;
        if (!hasCompletion || EXCLUDE.matcher(header).find()) return null;
        Matcher combined = ALIPAY_SUCCESS_AMOUNT.matcher(header);
        if (combined.find()) {
            Long cents = money(combined.group(1));
            return cents == null ? null : payment(ALIPAY, combinedText, cents, time, SCREEN, signal);
        }
        if (!SCREEN_TITLE.matcher(header).find() || (!knownCashier && !combinedText.contains("交易方式") && !combinedText.contains("付款方式"))) return null;
        Long cents = detectCents(header);
        return cents == null && !knownCashier ? null : payment(ALIPAY, combinedText, cents, time, SCREEN, signal);
    }

    static boolean wechatCheckoutBridge(String name) {
        return "com.tencent.mm.plugin.wallet_index.ui.OrderHandlerUI".equals(name);
    }

    static boolean wechatLiteCheckout(String name) {
        return name != null && name.startsWith("com.tencent.mm.plugin.lite.ui.WxaLiteApp");
    }

    static boolean wechatKindaCheckout(String name) {
        return "com.tencent.mm.framework.app.UIPageFragmentActivity".equals(name);
    }

    static boolean wechatCheckoutEntry(String name) {
        if (name == null) return false;
        return wechatCheckoutBridge(name)
                || name.contains("Remittance")
                || name.contains("BaseScanUI")
                || name.contains("AppBrandUI")
                || name.contains("WalletOfflineCoinPurseUI")
                || name.contains("CollectMainUI")
                || name.contains("LuckyMoney")
                || name.contains("MallIndex")
                || name.contains("MMWebViewUI");
    }

    static boolean wechatBarcodeCheckout(String name) {
        return name != null && name.contains("WalletOfflineCoinPurseUI");
    }

    static boolean wechatSender(String name) {
        return WECHAT_SENDER.matcher(normalize(name)).matches();
    }

    static Payment detect(String platform, String title, String body, String route, long time, int source, String signal) {
        title = normalize(title);
        body = normalize(body);
        String all = title + "\n" + body;
        if (EXCLUDE.matcher(all).find()) return null;
        if (source == SCREEN) {
            Matcher result = SCREEN_TITLE.matcher(body);
            if (!result.find()) return null;
            Long cents = detectCents(all);
            if (cents == null && result.group(1) != null) cents = money(result.group(1));
            if (!resultRoute(route) && !(paymentRoute(route) || wechatLiteCheckout(route))) return null;
            if (!resultRoute(route) && cents == null && !COMPLETE_BUTTON.matcher(body).find()) return null;
            return payment(platform, all, cents, time, source, signal);
        } else {
            if (WECHAT.equals(platform) && !wechatSender(title)
                    && !(WECHAT_APP_TITLE.matcher(title).matches() && WECHAT_BODY_SENDER.matcher(body).find())
                    && !WECHAT_BODY_SENDER.matcher(body).find()) return null;
            if (!SUCCESS.matcher(all).find() && !(WECHAT.equals(platform)
                    && Pattern.compile("消费金额|实付金额|支付金额|付款金额|扣款金额").matcher(all).find()
                    && detectCents(all) != null)) return null;
        }
        return payment(platform, all, detectCents(all), time, source, signal);
    }

    private static Payment payment(String platform, String all, Long cents, long time, int source, String signal) {
        Matcher order = ORDER.matcher(all);
        String merchant = detectMerchant(all, source);
        String category = inferCategory(merchant, all);
        return new Payment(platform, cents, merchant, category,
                order.find() ? order.group(1) : "", time, source, signal);
    }

    static String detectMerchant(String all, int source) {
        Matcher transfer = TRANSFER_RECIPIENT.matcher(all);
        if (transfer.find()) {
            String raw = transfer.group(1) != null ? transfer.group(1) : transfer.group(2);
            String candidate = cleanMerchant(raw);
            if (!candidate.isEmpty()) return candidate;
        }
        Matcher labeled = MERCHANT.matcher(all);
        while (labeled.find()) {
            String candidate = cleanMerchant(labeled.group(1));
            if (!candidate.isEmpty()) return candidate;
        }
        Matcher phrase = PAYEE_PHRASE.matcher(all);
        while (phrase.find()) {
            String raw = phrase.group(1) != null ? phrase.group(1) : phrase.group(2);
            String candidate = cleanMerchant(raw);
            if (!candidate.isEmpty()) return candidate;
        }
        if (source == SCREEN || source == CHECKOUT || source == RECEIPT) {
            String[] lines = all.split("\\r?\\n");
            int headingIdx = -1;
            for (int i = 0; i < lines.length; i++) {
                if (Pattern.compile(COMPLETED).matcher(normalize(lines[i])).find()) {
                    headingIdx = i;
                    break;
                }
            }
            // Prefer standalone merchant lines appearing after the completion heading so top-bar chrome is never picked.
            if (headingIdx >= 0) {
                for (int i = headingIdx + 1; i < lines.length; i++) {
                    String candidate = cleanMerchant(lines[i]);
                    if (candidate.length() >= 2 && candidate.length() <= 32) return candidate;
                }
            }
            for (String rawLine : lines) {
                String candidate = cleanMerchant(rawLine);
                if (candidate.length() >= 2 && candidate.length() <= 32) {
                    return candidate;
                }
            }
        }
        return "";
    }

    private static String cleanMerchant(String raw) {
        if (raw == null) return "";
        String value = normalize(raw);
        value = TRAILING_MONEY.matcher(value).replaceAll("").trim();
        value = value.replaceAll("^[：:·•\\-—\\s]+|[：:·•\\-—。！!，,\\s]+$", "").trim();
        if (value.isEmpty() || value.length() > 40) return "";
        if (!HAS_LETTER_OR_HAN.matcher(value).find()) return "";
        if (NOISE_LINE.matcher(value).matches()) return "";
        if (ACCESSIBILITY_CHROME.matcher(value).matches()) return "";
        if (AMOUNT_ONLY_LINE.matcher(value).matches()) return "";
        if (DATE_ONLY_LINE.matcher(value).matches()) return "";
        if (BANK_CARD_LINE.matcher(value).matches()) return "";
        if (value.contains("优惠") && value.length() <= 14) return "";
        if (value.startsWith("实付") || value.startsWith("付款金额") || value.startsWith("支付金额") || value.startsWith("消费金额")) {
            return "";
        }
        return value;
    }

    static String inferCategory(String merchant, String rawText) {
        String cat = matchCategory(merchant);
        if (!cat.isEmpty()) return cat;
        return matchCategory(rawText);
    }

    private static String matchCategory(String text) {
        if (text == null || text.isEmpty()) return "";
        if (CAT_TRANSFER.matcher(text).find()) return "转账";
        if (CAT_FOOD.matcher(text).find()) return "餐饮";
        if (CAT_TRANSPORT.matcher(text).find()) return "交通";
        if (CAT_BILLS.matcher(text).find()) return "缴费";
        if (CAT_MEDICAL.matcher(text).find()) return "医疗";
        if (CAT_ENTERTAINMENT.matcher(text).find()) return "娱乐";
        if (CAT_SHOPPING.matcher(text).find()) return "购物";
        if (CAT_DAILY.matcher(text).find()) return "日用";
        return "";
    }

    static Payment wechatReceipt(String body, long now) {
        String text = normalize(body);
        Matcher order = ORDER.matcher(text);
        Matcher date = RECEIPT_DATE.matcher(text);
        if (!order.find() || !date.find()
                || Pattern.compile("已退款|全额退款|退款成功|支付失败|已撤销|提现成功|充值成功|已收款|收款到账").matcher(text).find()) return null;
        Matcher debit = DEBIT.matcher(text);
        Long cents = debit.find() ? money(debit.group(1)) : null;
        if (cents == null) {
            if (!Pattern.compile("支付成功|付款成功|支付完成|商户消费|消费金额|付款金额").matcher(text).find()) return null;
            cents = detectCents(text);
        }
        if (cents == null) return null;
        try {
            long time = LocalDateTime.parse(date.group(1) + "/" + date.group(2) + "/" + date.group(3) + " " + date.group(4),
                    DATE_TIME).atZone(ZoneId.of("Asia/Shanghai")).toInstant().toEpochMilli();
            if (now - time > 48 * 60 * 60_000L || time > now + 60_000) return null;
            return payment(WECHAT, text, cents, time, RECEIPT, "receipt:" + digest(order.group(1)));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static Long detectCents(String text) {
        Matcher fields = AMOUNT_FIELD.matcher(text);
        if (fields.find()) {
            Long cents = money(fields.group(1));
            if (cents != null) return cents;
        }
        Matcher labeled = LABELED.matcher(text);
        while (labeled.find()) {
            if (labeled.group(1).isEmpty() && labeled.group(3) == null) continue;
            Long cents = money(labeled.group(2));
            if (cents != null) return cents;
        }
        Matcher currency = CURRENCY.matcher(text);
        Long only = null;
        while (currency.find()) {
            Long cents = money(currency.group(1) != null ? currency.group(1) : currency.group(2));
            if (cents == null) continue;
            if (only != null && !only.equals(cents)) return null;
            only = cents;
        }
        if (only != null) return only;
        // Some result pages expose the amount as a standalone decimal node.
        Matcher decimal = Pattern.compile("(?m)^\\s*([0-9]{1,9}\\.[0-9]{2})\\s*$").matcher(text);
        while (decimal.find()) {
            Long cents = money(decimal.group(1));
            if (only != null && !only.equals(cents)) return null;
            only = cents;
        }
        return only;
    }

    static String normalize(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFKC)
                .replace("\u200b", "").replace("\ufeff", "").trim();
    }

    static Long money(String value) {
        String clean = normalize(value).replace(",", "").replace("¥", "").replace("元", "").trim();
        if (!POSITIVE_INPUT.matcher(clean).matches()) return null;
        long cents = new BigDecimal(clean).movePointRight(2).longValueExact();
        return cents > 0 ? cents : null;
    }

    static String decimal(long cents) {
        return BigDecimal.valueOf(cents, 2).toPlainString();
    }

    static String format(long cents) {
        return "¥" + String.format(Locale.CHINA, "%,.2f", BigDecimal.valueOf(cents, 2));
    }

    static String digest(String value) {
        return digest(value.getBytes(StandardCharsets.UTF_8));
    }

    static String digest(byte[] value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(value);
            StringBuilder hex = new StringBuilder();
            for (byte item : bytes) {
                hex.append(Character.forDigit((item >>> 4) & 15, 16));
                hex.append(Character.forDigit(item & 15, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
