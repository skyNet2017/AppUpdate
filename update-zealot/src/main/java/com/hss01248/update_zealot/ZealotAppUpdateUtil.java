package com.hss01248.update_zealot;

import android.app.Activity;
import android.app.ProgressDialog;
import android.text.TextUtils;
import android.util.Log;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.blankj.utilcode.util.ActivityUtils;
import com.blankj.utilcode.util.AppUtils;
import com.blankj.utilcode.util.LogUtils;
import com.blankj.utilcode.util.ThreadUtils;
import com.blankj.utilcode.util.Utils;
import com.vector.update_app.UpdateAppBean;
import com.vector.update_app.UpdateAppManager;
import com.vector.update_app.UpdateCallback;
import com.vector.update_app.listener.ExceptionHandler;

import java.lang.ref.WeakReference;
import java.net.URLEncoder;

/**
 * Zealot App 内检查更新入口。
 * <p>
 * Zealot 6.2.x 的 /api/apps/latest 若带 release_version/build_version 会服务端 500，
 * 因此只传 channel_key，在客户端比较 versionCode。
 * <p>
 * 自动检查用 {@link #doUpdate()}（静默）；用户手动点击用 {@link #checkUpdateWithUi()}，
 * 会显示 loading，并在已是最新版本或检查失败时 Toast。
 */
public class ZealotAppUpdateUtil {

    private static final String TAG = "update-zealot";
    public static final String DEFAULT_ENDPOINT = "https://appstore.timefly.art";

    private static WeakReference<ProgressDialog> loadingDialog;

    /**
     * 自动检查更新：不显示 loading，也不提示结果。
     */
    public static void doUpdate() {
        doUpdate(null, null, false, newLogExceptionHandler());
    }

    /**
     * 手动检查更新：显示 loading；已是最新版本时 Toast“当前已是最新版本”，失败时提示重试。
     */
    public static void checkUpdateWithUi() {
        doUpdate(null, null, true, newLogExceptionHandler());
    }

    /**
     * 兼容旧调用：显式传入 endpoint / channelKey / 异常处理器，静默检查。
     */
    public static void doUpdate(@Nullable String endpoint, @Nullable String channelKey,
                                ExceptionHandler handler) {
        doUpdate(endpoint, channelKey, false, handler);
    }

    private static void doUpdate(@Nullable String endpoint, @Nullable String channelKey,
                                 final boolean showUi, @Nullable ExceptionHandler handler) {
        String[] cfg = readBuildConfig();
        if (TextUtils.isEmpty(endpoint)) {
            endpoint = cfg[0];
        }
        if (TextUtils.isEmpty(channelKey)) {
            channelKey = cfg[1];
        }
        if (TextUtils.isEmpty(endpoint)) {
            endpoint = DEFAULT_ENDPOINT;
        }
        if (TextUtils.isEmpty(channelKey)) {
            Log.w(TAG, "未配置 zealot_channel_key，无法发起更新请求");
            LogUtils.w("app更新->未配置 zealot_channel_key，无法发起更新请求");
            if (showUi) {
                toast("检查更新失败：未配置更新渠道");
            }
            return;
        }

        String base = endpoint.endsWith("/") ? endpoint.substring(0, endpoint.length() - 1) : endpoint;
        String url = base + "/api/apps/latest?channel_key=" + enc(channelKey);

        Log.i(TAG, "check update local=" + AppUtils.getAppVersionName()
                + "(" + AppUtils.getAppVersionCode() + ") url=" + url);
        LogUtils.i("zealot check update: " + url);
        UpdateAppManager manager = new UpdateAppManager
                .Builder()
                .setUpdateUrl(url)
                .handleException(handler == null ? newLogExceptionHandler() : handler)
                .setHttpManager(new UpdateAppZealot())
                .build();
        manager.checkNewApp(new ZealotUpdateCallback(showUi));
    }

    private static ExceptionHandler newLogExceptionHandler() {
        return new ExceptionHandler() {
            @Override
            public void onException(Exception e) {
                Log.e(TAG, "doUpdate exception", e);
                LogUtils.w(e);
            }
        };
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return s == null ? "" : s;
        }
    }

    private static String[] readBuildConfig() {
        String endpoint = null;
        String channelKey = null;
        Class<?> reflect = null;
        try {
            reflect = Class.forName(AppUtils.getAppPackageName() + ".BuildConfig");
        } catch (ClassNotFoundException e) {
            LogUtils.i(e);
            String path = Utils.getApp().getClass().getName();
            path = path.substring(0, path.lastIndexOf("."));
            try {
                reflect = Class.forName(path + ".BuildConfig");
            } catch (ClassNotFoundException ex) {
                LogUtils.w(ex);
            }
        }
        if (reflect == null) {
            Log.w(TAG, "没有找到 BuildConfig");
            return new String[]{null, null};
        }
        try {
            endpoint = (String) reflect.getDeclaredField("zealot_endpoint").get(null);
            channelKey = (String) reflect.getDeclaredField("zealot_channel_key").get(null);
            Log.i(TAG, "BuildConfig endpoint=" + endpoint + " channelKey="
                    + (channelKey == null ? "null" : channelKey.substring(0, Math.min(8, channelKey.length())) + "..."));
        } catch (Throwable e) {
            Log.e(TAG, "读 BuildConfig 失败", e);
        }
        return new String[]{endpoint, channelKey};
    }

    private static void showLoading() {
        ThreadUtils.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Activity activity = ActivityUtils.getTopActivity();
                if (activity == null || activity.isFinishing()) {
                    Log.w(TAG, "没有可用的 Activity，跳过 loading");
                    return;
                }
                dismissLoadingOnUiThread();
                try {
                    ProgressDialog dialog = new ProgressDialog(activity);
                    dialog.setMessage("正在检查更新…");
                    dialog.setCancelable(false);
                    dialog.setCanceledOnTouchOutside(false);
                    dialog.show();
                    loadingDialog = new WeakReference<>(dialog);
                } catch (Throwable e) {
                    Log.w(TAG, "显示 loading 失败", e);
                }
            }
        });
    }

    private static void dismissLoading() {
        ThreadUtils.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                dismissLoadingOnUiThread();
            }
        });
    }

    private static void dismissLoadingOnUiThread() {
        ProgressDialog dialog = loadingDialog == null ? null : loadingDialog.get();
        loadingDialog = null;
        if (dialog == null) {
            return;
        }
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable e) {
            Log.w(TAG, "关闭 loading 失败", e);
        }
    }

    private static void toast(final String message) {
        ThreadUtils.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    Toast.makeText(Utils.getApp(), message, Toast.LENGTH_SHORT).show();
                } catch (Throwable e) {
                    Log.w(TAG, "Toast 失败: " + message, e);
                }
            }
        });
    }

    private static class ZealotUpdateCallback extends UpdateCallback {

        private final boolean showUi;

        ZealotUpdateCallback(boolean showUi) {
            this.showUi = showUi;
        }

        @Override
        protected void onBefore() {
            if (showUi) {
                showLoading();
            }
        }

        @Override
        protected void onAfter() {
            if (showUi) {
                dismissLoading();
            }
        }

        @Override
        protected void hasNewApp(UpdateAppBean updateApp, UpdateAppManager updateAppManager) {
            if (showUi) {
                dismissLoading();
            }
            super.hasNewApp(updateApp, updateAppManager);
        }

        @Override
        protected void noNewApp(String error) {
            if (!showUi) {
                LogUtils.w(TAG + " noNewApp: " + error);
                return;
            }
            dismissLoading();
            if (UpdateAppManager.NO_NEW_VERSION.equals(error)) {
                toast("当前已是最新版本");
            } else {
                Log.w(TAG, "check update failed: " + error);
                toast("检查更新失败，请稍后重试");
            }
        }
    }
}
