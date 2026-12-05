package com.vector.update_app;

import android.Manifest;
import android.app.Activity;
import android.app.Dialog;
import android.app.ProgressDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Environment;
import android.os.IBinder;
import android.text.TextUtils;
import android.util.Log;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.FragmentActivity;

import com.blankj.utilcode.util.ActivityUtils;
import com.blankj.utilcode.util.AppUtils;
import com.blankj.utilcode.util.LogUtils;
import com.blankj.utilcode.util.ThreadUtils;
import com.blankj.utilcode.util.ToastUtils;
import com.blankj.utilcode.util.Utils;
import com.vector.update_app.listener.ExceptionHandler;
import com.vector.update_app.listener.ExceptionHandlerHelper;
import com.vector.update_app.listener.IUpdateDialogFragmentListener;
import com.vector.update_app.service.DownloadService;
import com.vector.update_app.utils.AppUpdateUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 版本更新管理器
 */
public class UpdateAppManager {

    public static boolean isGuideToGooglePlay() {
        return guideToGooglePlay;
    }

    public static void setGuideToGooglePlay(boolean guideToGooglePlay) {
        UpdateAppManager.guideToGooglePlay = guideToGooglePlay;
        if(guideToGooglePlay){
            //检查包名是否存在:
            String url = "https://play.google.com/store/apps/details?id="+AppUtils.getAppPackageName();
            //404代表不存在
            defaultHttpImpl.asyncGet(url, new HashMap<>(), new HttpManager.Callback() {
                @Override
                public void onResponse(String result) {

                }

                @Override
                public void onError(String error) {
                    if(!TextUtils.isEmpty(error)){
                        if(error.startsWith("404")){
                            UpdateAppManager.guideToGooglePlay = false;
                        }
                    }
                    UpdateAppManager.guideToGooglePlay = false;
                }
            });

        }
    }

    static  boolean guideToGooglePlay;

    public static boolean hasNewVersion() {
        return hasNewVersion;
    }

    static boolean hasNewVersion;

    public static boolean isDownloadByBrowser() {

        if(downloadByBrowser){
            return true;
        }
        if(isPermissionDeclared(Utils.getApp(), Manifest.permission.REQUEST_INSTALL_PACKAGES)){
            return false;
        }
        //如果没有声明安装权限,那么不管外面怎么设置,都跳到外部浏览器去下载
        return true;
    }

    public static boolean isPermissionDeclared(Context context, String permission) {
        try {
            // 获取应用的PackageInfo对象
            PackageManager packageManager = context.getPackageManager();
            PackageInfo packageInfo = packageManager.getPackageInfo(context.getPackageName(), PackageManager.GET_PERMISSIONS);
            // 获取权限组
            String[] requestedPermissions = packageInfo.requestedPermissions;
            // 检查权限是否在权限组中
            for (String requestedPermission : requestedPermissions) {
                if (requestedPermission.equals(permission)) {
                    return true;
                }
            }
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
        }
        return false;
    }

    public static void setDownloadByBrowser(boolean downloadByBrowser) {
        UpdateAppManager.downloadByBrowser = downloadByBrowser;
    }

    static  boolean downloadByBrowser;
    final static String INTENT_KEY = "update_dialog_values";
    final static String THEME_KEY = "theme_color";
    final static String TOP_IMAGE_KEY = "top_resId";
    private final static String UPDATE_APP_KEY = "UPDATE_APP_KEY";
    private static final String TAG = UpdateAppManager.class.getSimpleName();

    /**
     * 服务端检查成功但本地已是最新版本时，回调 {@link UpdateCallback#noNewApp(String)} 的标记。
     */
    public static final String NO_NEW_VERSION = "更新开关关闭";

    public static void setDefaultHttpImpl(HttpManager defaultHttpImpl) {
        UpdateAppManager.defaultHttpImpl = defaultHttpImpl;
    }

    static HttpManager defaultHttpImpl;

    public static void setGetParam(IGetParam getParam) {
        UpdateAppManager.getParam = getParam;
    }

    static IGetParam getParam;
    private Map<String, String> mParams;
    // 是否忽略默认参数，解决
    private boolean mIgnoreDefParams = false;
    private Activity mActivity;
    private HttpManager mHttpManager;
    private String mUpdateUrl;
    private int mThemeColor;
    private
    @DrawableRes
    int mTopPic;
    private String mAppKey;
    private UpdateAppBean mUpdateApp;
    private String mTargetPath;
    private boolean isPost;
    private boolean mHideDialog;
    private boolean mShowIgnoreVersion;
    private boolean mDismissNotificationProgress;
    private boolean mOnlyWifi;

    private boolean showLoadingAndToastError;
    //自定义参数
    private IUpdateDialogFragmentListener mUpdateDialogFragmentListener;
    private boolean fromAppStart;
    private UpdateAppManager(Builder builder) {
        mActivity = builder.getActivity();
        mHttpManager = builder.getHttpManager();
        mUpdateUrl = builder.getUpdateUrl();
        showLoadingAndToastError = builder.showLoadingAndToastError;
        fromAppStart = builder.fromAppStart;

        mThemeColor = builder.getThemeColor();
        mTopPic = builder.getTopPic();

        mIgnoreDefParams = builder.isIgnoreDefParams();
        if(!mIgnoreDefParams) {
            mAppKey = builder.getAppKey();
        }
        mTargetPath = builder.getTargetPath();
        isPost = builder.isPost();
        mParams = builder.getParams();
        mHideDialog = builder.isHideDialog();
        mShowIgnoreVersion = builder.isShowIgnoreVersion();
        mDismissNotificationProgress = builder.isDismissNotificationProgress();
        mOnlyWifi = builder.isOnlyWifi();
        mUpdateDialogFragmentListener = builder.getUpdateDialogFragmentListener();
    }

    /**
     * 可以直接利用下载功能，
     *
     * @param context          上下文
     * @param updateAppBean    下载信息配置
     * @param downloadCallback 下载回调
     */
    public static void download(final Context context, @NonNull final UpdateAppBean updateAppBean, @Nullable final DownloadService.DownloadCallback downloadCallback) {

        if (updateAppBean == null) {
            throw new NullPointerException("updateApp 不能为空");
        }

        DownloadService.bindService(context.getApplicationContext(), new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                ((DownloadService.DownloadBinder) service).start(updateAppBean, downloadCallback);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {

            }
        });
    }

    public Context getContext() {
        return mActivity;
    }

    /**
     * 跳转到更新页面
     */
//    public void showDialog() {
//        if (verify()) return;
//
//
//        if (mActivity != null && !mActivity.isFinishing()) {
//            Intent updateIntent = new Intent(mActivity, DialogActivity.class);
//            fillUpdateAppData();
//            updateIntent.putExtra(INTENT_KEY, mUpdateApp);
//            if (mThemeColor != 0) {
//                updateIntent.putExtra(THEME_KEY, mThemeColor);
//            }
//
//            if (mTopPic != 0) {
//                updateIntent.putExtra(TOP_IMAGE_KEY, mTopPic);
//            }
//            mActivity.startActivity(updateIntent);
//        }
//
//    }

    /**
     * @return 新版本信息
     */
    public UpdateAppBean fillUpdateAppData() {
        if (mUpdateApp != null) {
            mUpdateApp.setTargetPath(mTargetPath);
            mUpdateApp.setHttpManager(mHttpManager);
            mUpdateApp.setHideDialog(mHideDialog);
            mUpdateApp.showIgnoreVersion(mShowIgnoreVersion);
            mUpdateApp.dismissNotificationProgress(mDismissNotificationProgress);
            mUpdateApp.setOnlyWifi(mOnlyWifi);
            return mUpdateApp;
        }

        return null;
    }


    private boolean notUpdate() {
        if(AppUtils.getAppVersionCode() >= mUpdateApp.getVersionCode()){
            LogUtils.i("远程app版本号小于等于当前版本号",AppUtils.getAppVersionCode(),mUpdateApp.getVersionCode());
            return true;
        }
        //版本忽略
        if (mShowIgnoreVersion && AppUpdateUtils.isNeedIgnore(mActivity, mUpdateApp.getNewVersion())) {
            return true;
        }

//        String preSuffix = "/storage/emulated";

        if (TextUtils.isEmpty(mTargetPath)
//                || !mTargetPath.startsWith(preSuffix)
                ) {
            Log.e(TAG, "下载路径错误:" + mTargetPath);
            return true;
        }
        return mUpdateApp == null;
    }


    /**
     * 跳转到更新页面
     */
    public void showDialogFragment() {
        // 请求返回时原 Activity 可能已经 finish（启动页/引导页已关闭），
        // 此时重新取当前栈顶的 FragmentActivity，避免更新弹窗直接丢失。
        Activity host = resolveHostActivity();
        if (host == null) {
            LogUtils.w("没有可用的 FragmentActivity，跳过更新弹窗");
            return;
        }
        mActivity = host;

        //校验
        if (notUpdate()) return;
        hasNewVersion = true;
        if(!mUpdateApp.isShowDialogWhenAppStart() && fromAppStart){
            LogUtils.d("配置了不在app启动时显示");
            return;
        }

        Bundle bundle = new Bundle();
        //添加信息，
        fillUpdateAppData();
        bundle.putSerializable(INTENT_KEY, mUpdateApp);
        if (mThemeColor != 0) {
            bundle.putInt(THEME_KEY, mThemeColor);
        }

        if (mTopPic != 0) {
            bundle.putInt(TOP_IMAGE_KEY, mTopPic);
        }

        UpdateDialogFragment
                .newInstance(bundle)
                .setUpdateDialogFragmentListener(mUpdateDialogFragmentListener)
                .show(((FragmentActivity) host).getSupportFragmentManager(), "dialog");
    }

    /**
     * 取当前可用的 FragmentActivity：优先栈顶，其次最初传入的 Activity，
     * 最后从 ActivityUtils 的栈里找最近一个未 finish 的页面。
     */
    @Nullable
    private Activity resolveHostActivity() {
        Activity top = ActivityUtils.getTopActivity();
        if (isUsableHost(top)) {
            return top;
        }
        if (isUsableHost(mActivity)) {
            return mActivity;
        }
        try {
            List<Activity> activities = ActivityUtils.getActivityList();
            for (int i = activities.size() - 1; i >= 0; i--) {
                Activity activity = activities.get(i);
                if (isUsableHost(activity)) {
                    return activity;
                }
            }
        } catch (Throwable t) {
            LogUtils.w(t);
        }
        return null;
    }

    private static boolean isUsableHost(@Nullable Activity activity) {
        return activity instanceof FragmentActivity
                && !activity.isFinishing()
                && !activity.isDestroyed();
    }

    /**
     * 静默更新
     */
    public void silenceUpdate() {
        checkNewApp(new SilenceUpdateCallback());
    }

    /**
     * 最简方式
     */

    public void update() {
        checkNewApp(new UpdateCallback());
    }

    /**
     * 检测是否有新版本
     *
     * @param callback 更新回调
     */
    public void checkNewApp(final UpdateCallback callback) {
        if (callback == null) {
            return;
        }
        callback.onBefore();

        /*if (DownloadService.isRunning || UpdateDialogFragment.isShow) {
            callback.onAfter();
            Toast.makeText(mActivity, mActivity.getResources().getString(R.string.update_app_is_updating), Toast.LENGTH_SHORT).show();
            return;
        }*/

        //拼接参数
        Map<String, String> params = new HashMap<String, String>();
        if(!mIgnoreDefParams) {
            if (!TextUtils.isEmpty(mAppKey)) {
                params.put("appKey", mAppKey);
            }
            String versionName = AppUpdateUtils.getVersionName(mActivity);
            //过滤掉，debug 这情况
            if (versionName.endsWith("-debug")) {
                versionName = versionName.substring(0, versionName.lastIndexOf('-'));
            }
            if (!TextUtils.isEmpty(versionName)) {
                params.put("version", versionName);
            }
        }

        //添加自定义参数，其实可以实现HttManager中添加
        if (mParams != null && !mParams.isEmpty()) {
            //清空，那就使用自定参数
            params.clear();
            params.putAll(mParams);
        }

        //网络请求
        if (isPost) {
            mHttpManager.asyncPost(mUpdateUrl, params, new HttpManager.Callback() {
                @Override
                public void onResponse(String result) {
                    callback.onAfter();
                    if (result != null) {
                        processData(result, callback);
                    }
                }

                @Override
                public void onError(String error) {
                    callback.onAfter();
                    callback.noNewApp(error);
                }
            });
        } else {
            mHttpManager.asyncGet(mUpdateUrl, params, new HttpManager.Callback() {
                Dialog dialog ;

                @Override
                public void onStart() {
                    HttpManager.Callback.super.onStart();
                    if(showLoadingAndToastError){
                        ThreadUtils.getMainHandler().post(new Runnable() {
                            @Override
                            public void run() {
                                dialog = new ProgressDialog(ActivityUtils.getTopActivity());
                                dialog.show();
                            }
                        });

                    }
                }

                @Override
                public void onResponse(String result) {
                    callback.onAfter();
                    ThreadUtils.getMainHandler().post(new Runnable() {
                        @Override
                        public void run() {
                           if(dialog != null){
                               dialog.dismiss();
                           }
                        }
                    });
                    if (result != null) {
                        processData(result, callback);
                    }
                }

                @Override
                public void onError(String error) {
                    callback.onAfter();
                    ThreadUtils.getMainHandler().post(new Runnable() {
                        @Override
                        public void run() {
                            if(dialog != null){
                                dialog.dismiss();
                                if(!TextUtils.isEmpty(error)){
                                    ToastUtils.showLong(error);
                                }
                            }
                        }
                    });
                    callback.noNewApp(error);
                }
            });
        }
    }

    /**
     * 后台下载
     *
     * @param downloadCallback 后台下载回调
     */
    public void download(@Nullable final DownloadService.DownloadCallback downloadCallback) {
        if (mUpdateApp == null) {
            throw new NullPointerException("updateApp 不能为空");
        }
        mUpdateApp.setTargetPath(mTargetPath);
        mUpdateApp.setHttpManager(mHttpManager);
        DownloadService.bindService(mActivity.getApplicationContext(), new ServiceConnection() {
            @Override
            public void onServiceConnected(ComponentName name, IBinder service) {
                ((DownloadService.DownloadBinder) service).start(mUpdateApp, downloadCallback);
            }

            @Override
            public void onServiceDisconnected(ComponentName name) {

            }
        });
    }

    /**
     * 后台下载
     */
    public void download() {
        download(null);
    }

    /**
     * 解析
     *
     * @param result
     * @param callback
     */
    private void processData(String result, @NonNull UpdateCallback callback) {
        try {
            mUpdateApp = callback.parseJson(result);
            if (mUpdateApp.isUpdate()) {
                callback.hasNewApp(mUpdateApp, this);
                //假如是静默下载，可能需要判断，
                //是否wifi,
                //是否已经下载，如果已经下载直接提示安装
                //没有则进行下载，监听下载完成，弹出安装对话框

            } else {
                LogUtils.w("更新配置的总开关关闭");
                callback.noNewApp(NO_NEW_VERSION);
            }
        } catch (Exception ignored) {
            ignored.printStackTrace();
            callback.noNewApp(String.format("解析自定义更新配置消息出错[%s]", ignored.getMessage()));
        }
    }

    public static class Builder {
        //必须有
        private Activity mActivity = ActivityUtils.getTopActivity();
        //必须有
        private HttpManager mHttpManager = defaultHttpImpl;
        //必须有
        private String mUpdateUrl;

        private boolean showLoadingAndToastError;

        //1，设置按钮，进度条的颜色
        private int mThemeColor = 0;
        //2，顶部的图片
        private
        @DrawableRes
        int mTopPic = 0;
        //3,唯一的appkey
        private String mAppKey;
        //4,apk的下载路径
        private String mTargetPath;
        //5,是否是post请求，默认是get
        private boolean isPost;
        //6,自定义参数
        private Map<String, String> params;
        // 是否忽略默认参数，解决
        private boolean mIgnoreDefParams = false;
        //7,是否隐藏对话框下载进度条
        private boolean mHideDialog = false;
        private boolean mShowIgnoreVersion;
        private boolean dismissNotificationProgress;
        private boolean mOnlyWifi;

        public Builder setFromAppStart(boolean fromAppStart) {
            this.fromAppStart = fromAppStart;
            return this;
        }

        private boolean fromAppStart;
        private IUpdateDialogFragmentListener mUpdateDialogFragmentListener;

        public Map<String, String> getParams() {
            return params;
        }

        /**
         * 自定义请求参数
         *
         * @param params 自定义请求参数
         * @return Builder
         */
        public Builder setParams(Map<String, String> params) {
            this.params = params;
            return this;
        }

        public boolean isIgnoreDefParams() {
            return mIgnoreDefParams;
        }

        /**
         * @param ignoreDefParams 是否忽略默认的参数注入 appKey version
         * @return Builder
         */
        public Builder setIgnoreDefParams(boolean ignoreDefParams) {
            this.mIgnoreDefParams = ignoreDefParams;
            return this;
        }

        public Builder showLoadingAndToastError(boolean showLoadingAndToastError) {
            this.showLoadingAndToastError = showLoadingAndToastError;
            return this;
        }

        public boolean isPost() {
            return isPost;
        }

        /**
         * 是否是post请求，默认是get
         *
         * @param post 是否是post请求，默认是get
         * @return Builder
         */
        public Builder setPost(boolean post) {
            isPost = post;
            return this;
        }

        public String getTargetPath() {
            return mTargetPath;
        }

        /**
         * apk的下载路径，
         *
         * @param targetPath apk的下载路径，
         * @return Builder
         */
        public Builder setTargetPath(String targetPath) {
            mTargetPath = targetPath;
            return this;
        }

        public String getAppKey() {
            return mAppKey;
        }

        /**
         * 唯一的appkey
         *
         * @param appKey 唯一的appkey
         * @return Builder
         */
        public Builder setAppKey(String appKey) {
            mAppKey = appKey;
            return this;
        }

        public Activity getActivity() {
            return mActivity;
        }

        /**
         * 是否是post请求，默认是get
         *
         * @param activity 当前提示的Activity
         * @return Builder
         */
        public Builder setActivity(Activity activity) {
            mActivity = activity;
            return this;
        }

        public HttpManager getHttpManager() {
            return mHttpManager;
        }

        /**
         * 设置网络工具
         *
         * @param httpManager 自己实现的网络对象
         * @return Builder
         */
        public Builder setHttpManager(HttpManager httpManager) {
            mHttpManager = httpManager;
            return this;
        }

        public String getUpdateUrl() {
            return mUpdateUrl;
        }

        /**
         * 更新地址
         *
         * @param updateUrl 更新地址
         * @return Builder
         */
        public Builder setUpdateUrl(String updateUrl) {
            mUpdateUrl = updateUrl;
            return this;
        }

        public int getThemeColor() {
            return mThemeColor;
        }

        /**
         * 设置按钮，进度条的颜色
         *
         * @param themeColor 设置按钮，进度条的颜色
         * @return Builder
         */
        public Builder setThemeColor(int themeColor) {
            mThemeColor = themeColor;
            return this;
        }

        public int getTopPic() {
            return mTopPic;
        }

        /**
         * 顶部的图片
         *
         * @param topPic 顶部的图片
         * @return Builder
         */
        public Builder setTopPic(int topPic) {
            mTopPic = topPic;
            return this;
        }

        public IUpdateDialogFragmentListener getUpdateDialogFragmentListener() {
            return mUpdateDialogFragmentListener;
        }

        /**
         *  设置默认的UpdateDialogFragment监听器
         * @param updateDialogFragmentListener updateDialogFragmentListener 更新对话框关闭监听
         * @return Builder
         */
        public Builder setUpdateDialogFragmentListener(IUpdateDialogFragmentListener updateDialogFragmentListener) {
            this.mUpdateDialogFragmentListener = updateDialogFragmentListener;
            return this;
        }

        /**
         * @return 生成app管理器
         */
        public UpdateAppManager build() {
            //校验
            if (getActivity() == null || getHttpManager() == null || TextUtils.isEmpty(getUpdateUrl())) {
                throw new NullPointerException("必要参数不能为空");
            }
            if (TextUtils.isEmpty(getTargetPath())) {
                //sd卡是否存在
                String path = "";
                if (Environment.getExternalStorageState().equals(Environment.MEDIA_MOUNTED) || !Environment.isExternalStorageRemovable()) {
                    try {
                        path = getActivity().getExternalCacheDir().getAbsolutePath();
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                    if (TextUtils.isEmpty(path)) {
                        path = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).getAbsolutePath();
                    }
                } else {
                    path = getActivity().getCacheDir().getAbsolutePath();
                }
                setTargetPath(path);
            }
            if (TextUtils.isEmpty(getAppKey())) {
                String appKey = AppUpdateUtils.getManifestString(getActivity(), UPDATE_APP_KEY);
                if (!TextUtils.isEmpty(appKey)) {
                    setAppKey(appKey);
                }
            }
            return new UpdateAppManager(this);
        }

        /**
         * 是否隐藏对话框下载进度条
         *
         *
         * @return Builder
         */
        public Builder hideDialogOnDownloading() {
            mHideDialog = true;
            return this;
        }

        /**
         * @return 是否影藏对话框
         */
        public boolean isHideDialog() {
            return mHideDialog;
        }

        /**
         * 显示忽略版本
         *
         * @return 是否忽略版本
         */
        public Builder showIgnoreVersion() {
            mShowIgnoreVersion = true;
            return this;
        }

        public boolean isShowIgnoreVersion() {
            return mShowIgnoreVersion;
        }

        /**
         * 不显示通知栏进度条
         *
         * @return 是否显示进度条
         */
        public Builder dismissNotificationProgress() {
            dismissNotificationProgress = true;
            return this;
        }

        public boolean isDismissNotificationProgress() {
            return dismissNotificationProgress;
        }

        public Builder setOnlyWifi() {
            mOnlyWifi = true;
            return this;
        }

        public boolean isOnlyWifi() {
            return mOnlyWifi;
        }

        public Builder handleException(ExceptionHandler exceptionHandler) {
            ExceptionHandlerHelper.init(exceptionHandler);
            return this;
        }

    }

}

