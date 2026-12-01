package h.Hchat.hooks.items.payment.reply;

import android.net.Uri;
import android.text.TextUtils;

import h.Hchat.dexkit.DexFinder;
import h.Hchat.hooks.api.net.WeChatNetworkDispatcher;
import h.Hchat.hooks.core.HookCallback;
import h.Hchat.hooks.core.HookParam;
import h.Hchat.hooks.core.HookRegistry;
import h.Hchat.hooks.items.payment.core.RedPacketSettings;
import h.Hchat.hooks.items.payment.detect.RedPacketReflector;
import h.Hchat.utils.KavaReflector;

/**
 * 抢到红包后的祝福语网络请求。
 */
public final class RedPacketWishSender {
    private static final String TAG = "[Hchat:RedPacketWish]";
    public interface Logger {
        void log(String message);
    }

    private final DexFinder dexFinder;
    private final RedPacketSettings settings;
    private final WeChatNetworkDispatcher networkDispatcher;
    private final Logger logger;
    private volatile Object responseHook;

    public RedPacketWishSender(DexFinder dexFinder,
                               RedPacketSettings settings,
                               WeChatNetworkDispatcher networkDispatcher,
                               Logger logger) {
        this.dexFinder = dexFinder;
        this.settings = settings;
        this.networkDispatcher = networkDispatcher;
        this.logger = logger;
    }

    public void sendFromOpenResult(String fallbackSendId, Object jsonObj) {
        String sendId = readJson(jsonObj, "sendId");
        if (TextUtils.isEmpty(sendId)) sendId = readJson(jsonObj, "sendid");
        if (TextUtils.isEmpty(sendId)) sendId = fallbackSendId;

        String receiveId = readJson(jsonObj, "receiveId");
        if (TextUtils.isEmpty(receiveId)) receiveId = readJson(jsonObj, "receiveid");
        if (TextUtils.isEmpty(receiveId)) receiveId = readJson(jsonObj, "receive_id");

        String ver = readJson(jsonObj, "ver");
        if (TextUtils.isEmpty(ver)) ver = readJson(jsonObj, "hbVer");
        send(sendId, receiveId, ver);
    }

    /** UI 抢红包路径没有打开结果 JSON，只能从 nativeUrl 取 sendid。 */
    public void sendFromNativeUrl(String nativeUrl) {
        if (TextUtils.isEmpty(nativeUrl)) return;
        String sendId = "";
        String receiveId = "";
        String ver = "";
        try {
            Uri uri = Uri.parse(nativeUrl);
            sendId = uri.getQueryParameter("sendid");
            if (TextUtils.isEmpty(sendId)) sendId = uri.getQueryParameter("send_id");
            receiveId = uri.getQueryParameter("receiveid");
            if (TextUtils.isEmpty(receiveId)) receiveId = uri.getQueryParameter("receive_id");
            ver = uri.getQueryParameter("ver");
            if (TextUtils.isEmpty(ver)) ver = uri.getQueryParameter("hbver");
        } catch (Throwable e) {
            h.Hchat.utils.HLog.i(TAG + " 解析 nativeUrl 失败: " + e.getMessage());
        }
        send(sendId, receiveId, ver);
    }

    private void ensureResponseHook() {
        if (responseHook != null || dexFinder == null || dexFinder.wishWxHbClass == null) return;
        try {
            java.lang.reflect.Method method = KavaReflector.findMethodRecursive(
                    dexFinder.wishWxHbClass, "onGYNetEnd");
            if (method == null) return;
            responseHook = HookRegistry.get().hook(method, new HookCallback() {
                @Override
                public void after(HookParam param) {
                    try {
                        h.Hchat.utils.HLog.i(TAG + " 网络响应: method=" + param.getExecutable().getName()
                                + " args=" + java.util.Arrays.toString(param.getArgs()));
                    } catch (Throwable ignored) {
                    }
                }
            });
            h.Hchat.utils.HLog.i(TAG + " 已注册祝福响应监听");
        } catch (Throwable e) {
            h.Hchat.utils.HLog.e(TAG + " 注册祝福响应监听失败: " + e.getMessage(), e);
        }
    }

    private void send(String sendId, String receiveId, String ver) {
        boolean enabled = settings.getBoolean(RedPacketSettings.KEY_WISH_ENABLE, false);
        h.Hchat.utils.HLog.i(TAG + " 请求: enabled=" + enabled + " sendId=" + sendId
                + " receiveId=" + receiveId + " ver=" + ver);
        if (!enabled) {
            h.Hchat.utils.HLog.i(TAG + " 跳过: 自动祝福开关未开启");
            return;
        }
        if (TextUtils.isEmpty(sendId)) {
            h.Hchat.utils.HLog.i(TAG + " 跳过: sendId 为空");
            return;
        }

        String wishText = chooseWishText();
        if (TextUtils.isEmpty(wishText)) {
            h.Hchat.utils.HLog.i(TAG + " 跳过: 祝福语为空");
            return;
        }

        try {
            ensureResponseHook();
            if (dexFinder.wishWxHbClass != null && dexFinder.wishWxHbCtor != null) {
                Object request = KavaReflector.newInstance(dexFinder.wishWxHbCtor,
                        sendId,
                        wishText,
                        TextUtils.isEmpty(receiveId) ? "" : receiveId,
                        TextUtils.isEmpty(ver) ? "v1.0" : ver);
                if (networkDispatcher.send(request)) {
                    h.Hchat.utils.HLog.i(TAG + " 已发送: " + wishText);
                    log("自动祝福已发送: " + wishText);
                } else {
                    h.Hchat.utils.HLog.e(TAG + " 发送失败: " + wishText);
                    log("自动祝福发送失败");
                }
            } else {
                h.Hchat.utils.HLog.e(TAG + " 祝福功能不可用: class=" + (dexFinder.wishWxHbClass != null)
                        + " ctor=" + (dexFinder.wishWxHbCtor != null)
                        + " dispatcher=" + networkDispatcher.isReady());
                log("祝福功能不可用: class=" + (dexFinder.wishWxHbClass != null)
                        + " ctor=" + (dexFinder.wishWxHbCtor != null)
                        + " dispatcher=" + networkDispatcher.isReady());
            }
        } catch (Throwable e) {
            log("ERROR sendWish: " + e.getMessage());
        }
    }

    private String chooseWishText() {
        String wishText = settings.getString(RedPacketSettings.KEY_WISH_TEXT, "谢谢老板");
        if (!settings.getBoolean(RedPacketSettings.KEY_WISH_RANDOM, false)) return wishText;
        String templates = settings.getString(RedPacketSettings.KEY_WISH_TEMPLATES, "");
        if (TextUtils.isEmpty(templates)) return wishText;
        String[] parts = templates.split("\\|");
        if (parts.length == 0) return wishText;
        String picked = parts[(int) (Math.random() * parts.length)].trim();
        return TextUtils.isEmpty(picked) ? wishText : picked;
    }

    private String readJson(Object jsonObj, String key) {
        return jsonObj != null ? RedPacketReflector.readJsonString(jsonObj, key) : null;
    }

    private void log(String message) {
        if (logger != null) logger.log(message);
    }
}
