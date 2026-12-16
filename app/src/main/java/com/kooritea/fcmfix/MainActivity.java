package com.kooritea.fcmfix;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.graphics.drawable.GradientDrawable;
import android.widget.LinearLayout;
import android.widget.Toast;
import androidx.appcompat.widget.SwitchCompat;
import androidx.recyclerview.widget.ConcatAdapter;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.kooritea.fcmfix.util.IceboxUtils;
import com.kooritea.fcmfix.util.ConfigSnapshot;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends AppCompatActivity {
    private AppListAdapter appListAdapter;
    private static XposedService xposedService;
    Set<String> allowList = new HashSet<>();
    JSONObject config = new JSONObject();
    private static boolean configWriteFailed;
    private static ConfigSnapshot savedConfig = new ConfigSnapshot(Collections.emptyMap());
    private static boolean serviceListenerRegistered;
    private static WeakReference<MainActivity> foregroundActivity = new WeakReference<>(null);

    private SharedPreferences getRemotePreferencesOrNull() {
        if (xposedService == null) {
            return null;
        }
        try {
            return xposedService.getRemotePreferences("config");
        } catch (Throwable e) {
            Log.e("getRemotePreferences", e.toString());
            return null;
        }
    }

    private void initXposedService() {
        foregroundActivity = new WeakReference<>(this);
        if (serviceListenerRegistered) return;
        try {
            XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                @Override
                public void onServiceBind(@NonNull XposedService service) {
                    if (xposedService != service) configWriteFailed = false;
                    xposedService = service;
                    MainActivity activity = foregroundActivity.get();
                    if (activity != null) {
                        activity.runOnUiThread(() -> {
                            activity.loadConfigFromRemotePreferences();
                            activity.refreshSettings();
                            if (activity.appListAdapter != null) {
                                activity.appListAdapter.notifyDataSetChanged();
                            }
                        });
                    }
                }

                @Override
                public void onServiceDied(@NonNull XposedService service) {
                    if (xposedService == service) {
                        xposedService = null;
                    }
                }
            });
            serviceListenerRegistered = true;
        } catch (Throwable e) {
            Log.e("initXposedService", e.toString());
        }
    }

    private void ensureDefaultConfigValues() {
        try {
            if (!this.config.has("allowList")) {
                this.config.put("allowList", new JSONArray());
            }
            if (!this.config.has("disableAutoCleanNotification")) {
                this.config.put("disableAutoCleanNotification", false);
            }
            if (!this.config.has("includeIceBoxDisableApp")) {
                this.config.put("includeIceBoxDisableApp", false);
            }
            if (!this.config.has("noResponseNotification")) {
                this.config.put("noResponseNotification", false);
            }
        } catch (JSONException e) {
            Log.e("ensureDefaultConfig", e.toString());
        }
    }

    private void loadConfigFromRemotePreferences() {
        ensureDefaultConfigValues();
        // libxposed service 101 updates its cache even when commit() fails.
        // Keep the last confirmed state until a successful retry or process restart.
        if (configWriteFailed) {
            applyConfigSnapshot(savedConfig);
            return;
        }
        SharedPreferences pref = getRemotePreferencesOrNull();
        if (pref == null) {
            return;
        }
        try {
            ConfigSnapshot next = new ConfigSnapshot(pref.getAll());
            applyConfigSnapshot(next);
            savedConfig = next;
        } catch (Exception e) {
            Log.e("loadRemoteConfig", e.toString());
        }
    }

    private void applyConfigSnapshot(ConfigSnapshot snapshot) {
        try {
            JSONObject next = new JSONObject();
            next.put("allowList", new JSONArray(snapshot.allowList));
            next.put("disableAutoCleanNotification", snapshot.getBoolean("disableAutoCleanNotification", false));
            next.put("includeIceBoxDisableApp", snapshot.getBoolean("includeIceBoxDisableApp", false));
            next.put("noResponseNotification", snapshot.getBoolean("noResponseNotification", false));
            allowList = new HashSet<>(snapshot.allowList);
            config = next;
        } catch (JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    private class AppInfo {
        public String name;
        public String packageName;
        public Drawable icon;
        public Boolean includeFcm = false;

        public AppInfo(PackageInfo packageInfo) {
            this.name = packageInfo.applicationInfo.loadLabel(getPackageManager()).toString();
            this.packageName = packageInfo.packageName;
            this.icon = packageInfo.applicationInfo.loadIcon(getPackageManager());
        }
    }

    private class AppListAdapter  extends RecyclerView.Adapter<AppListAdapter.ViewHolder> {

        private final List<AppInfo> mAppList;
        class ViewHolder extends RecyclerView.ViewHolder {
            View appView;
            ImageView icon;
            TextView name;

            TextView includeFcm;
            SwitchCompat isAllow;

            public ViewHolder(View view) {
                super(view);
                appView = view;
                icon = view.findViewById(R.id.icon);
                name = view.findViewById(R.id.name);

                includeFcm = view.findViewById(R.id.includeFcm);
                isAllow = view.findViewById(R.id.isAllow);
            }
        }

        public AppListAdapter(Set<String> allowListSet){
            List<AppInfo> _allowList = new ArrayList<>();
            List<AppInfo> _notAllowList = new ArrayList<>();
            List<AppInfo> _notFoundFcm = new ArrayList<>();
            PackageManager packageManager = getPackageManager();
            for(PackageInfo packageInfo : packageManager.getInstalledPackages(PackageManager.GET_RECEIVERS | PackageManager.MATCH_DISABLED_COMPONENTS | PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
                boolean flag = false;
                if (packageInfo.receivers == null || packageInfo.applicationInfo == null) continue;
                AppInfo appInfo = new AppInfo(packageInfo);
                for (ActivityInfo  receiverInfo : packageInfo.receivers ){
                    if(receiverInfo.name.equals("com.google.firebase.iid.FirebaseInstanceIdReceiver") || receiverInfo.name.equals("com.google.android.gms.measurement.AppMeasurementReceiver")){
                        flag = true;
                        appInfo.includeFcm = true;
                        break;
                    }
                }
                if(allowListSet.contains(appInfo.packageName)){
                    _allowList.add(appInfo);
                }else{
                    if(flag){
                        _notAllowList.add(appInfo);
                    }else{
                        _notFoundFcm.add(appInfo);
                    }
                }
            }
            class SortName implements Comparator<AppInfo> {
                final Collator localCompare = Collator.getInstance(Locale.getDefault());
                @Override
                public int compare(AppInfo a1, AppInfo a2) {
                    if(localCompare.compare(a1.name,a2.name)>0){
                        return 1;
                    }else if (localCompare.compare(a1.name, a2.name) < 0) {
                        return -1;
                    }
                    return 0;
                }
            }
            final SortName sortName = new SortName();
            _allowList.sort(sortName);
            _notAllowList.sort(sortName);
            _notFoundFcm.sort(sortName);
            _allowList.addAll(_notAllowList);
            _allowList.addAll(_notFoundFcm);
            this.mAppList = _allowList;
        }


        @SuppressLint("NotifyDataSetChanged")
        @NonNull
        @Override
        public AppListAdapter.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.app_item, parent, false);
            final ViewHolder holder = new ViewHolder(view);
            holder.appView.setOnClickListener(v -> {
                int position = holder.getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) {
                    return;
                }
                AppInfo appInfo = mAppList.get(position);
                Set<String> selected = new HashSet<>(allowList);
                if(selected.contains(appInfo.packageName)){
                    selected.remove(appInfo.packageName);
                }else{
                    selected.add(appInfo.packageName);
                }
                updateConfig(selected);
                appListAdapter.notifyDataSetChanged();
            });
            holder.appView.setOnLongClickListener(v -> {
                int position = holder.getBindingAdapterPosition();
                if (position == RecyclerView.NO_POSITION) return false;
                Toast.makeText(MainActivity.this, mAppList.get(position).packageName, Toast.LENGTH_LONG).show();
                return true;
            });
            return holder;
        }

        @Override
        public void onBindViewHolder(@NonNull AppListAdapter.ViewHolder holder, int position) {
            AppInfo appInfo = mAppList.get(position);
            holder.icon.setImageDrawable(appInfo.icon);
            holder.name.setText(appInfo.name);
            float top = position == 0 ? dp(21) : 0;
            float bottom = position == getItemCount() - 1 ? dp(21) : 0;
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(getColor(R.color.surface));
            bg.setCornerRadii(new float[]{top,top,top,top,bottom,bottom,bottom,bottom});
            holder.appView.setBackground(bg);
            holder.appView.setClipToOutline(true);
            holder.includeFcm.setVisibility(appInfo.includeFcm ? View.VISIBLE : View.GONE);
            setToggle(holder.appView, allowList.contains(appInfo.packageName));
            holder.isAllow.jumpDrawablesToCurrentState();
        }

        @Override
        public int getItemCount() {
            return mAppList.size();
        }
    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        RecyclerView recyclerView = findViewById(R.id.recycler_view);
        recyclerView.setLayoutManager(new LinearLayoutManager(this));

        initXposedService();

        try {
            if (ContextCompat.checkSelfPermission(this, IceboxUtils.SDK_PERMISSION) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{IceboxUtils.SDK_PERMISSION}, IceboxUtils.REQUEST_CODE);
            }
        } catch (Throwable ignored) {
        }

        loadConfigFromRemotePreferences();
        ConcatAdapter sections = new ConcatAdapter(new SettingsAdapter());
        recyclerView.setAdapter(sections);
        Set<String> selected = new HashSet<>(allowList);
        new Thread(() -> {
            AppListAdapter loaded = new AppListAdapter(selected);
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                appListAdapter = loaded;
                sections.addAdapter(loaded);
                refreshSettings();
                if (loaded.getItemCount() == 0 || (loaded.getItemCount() == 1
                        && getPackageName().equals(loaded.mAppList.get(0).packageName))) {
                    new AlertDialog.Builder(this)
                            .setTitle("请在系统设置中授予读取应用列表权限")
                            .setMessage("授予权限后重新打开 fcmfix。")
                            .setPositiveButton("重新加载", (dialog, which) -> recreate())
                            .setNegativeButton("取消", null).show();
                }
            });
        }, "AppList").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadConfigFromRemotePreferences();
        refreshSettings();
        if (appListAdapter != null) {
            appListAdapter.notifyDataSetChanged();
        }
    }

    private void updateConfig(){
        updateConfig(new HashSet<>(allowList));
    }

    private void updateConfig(Set<String> selected){
        try {
            ensureDefaultConfigValues();
            Map<String, Object> values = new HashMap<>();
            values.put("allowList", new HashSet<>(selected));
            values.put("disableAutoCleanNotification", config.getBoolean("disableAutoCleanNotification"));
            values.put("includeIceBoxDisableApp", config.getBoolean("includeIceBoxDisableApp"));
            values.put("noResponseNotification", config.getBoolean("noResponseNotification"));
            ConfigSnapshot next = new ConfigSnapshot(values);
            SharedPreferences pref = getRemotePreferencesOrNull();
            if (pref == null) {
                throw new IllegalStateException("XposedService 未连接，无法写入远程配置");
            }
            boolean saved = pref.edit()
                    .putBoolean("init", true)
                    .putStringSet("allowList", new HashSet<>(selected))
                    .putBoolean("disableAutoCleanNotification", this.config.getBoolean("disableAutoCleanNotification"))
                    .putBoolean("includeIceBoxDisableApp", this.config.getBoolean("includeIceBoxDisableApp"))
                    .putBoolean("noResponseNotification", this.config.getBoolean("noResponseNotification"))
                    .commit();
            if (!saved) {
                throw new IllegalStateException("配置写入失败");
            }
            applyConfigSnapshot(next);
            savedConfig = next;
            configWriteFailed = false;
        } catch (Throwable e) {
            Log.e("updateConfig",e.toString());
            configWriteFailed = true;
            applyConfigSnapshot(savedConfig);
            new AlertDialog.Builder(this).setTitle("更新配置文件失败")
                    .setMessage(e.getMessage() + "\n已保留上次成功保存的选择，请重试或重启 fcmfix 后核验。").show();
            return;
        }
        try {
            this.sendBroadcast(new Intent("com.kooritea.fcmfix.update.config"));
        } catch (RuntimeException e) {
            // Persistence succeeded; the remote preference listener also reloads hooks.
            Log.w("updateConfig", "Saved, but compatibility broadcast failed", e);
        }
    }

    @Override
    protected void onDestroy() {
        if (foregroundActivity.get() == this) foregroundActivity.clear();
        super.onDestroy();
    }

    private View keepNotifications, wakeFrozen, hideIcon, selectAll;
    private TextView listTitle;

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private ComponentName launcher() {
        return new ComponentName(this, getPackageName() + ".Home");
    }

    private void setToggle(View row, boolean checked) {
        SwitchCompat toggle = row.findViewById(R.id.isAllow);
        toggle.setChecked(checked);
        androidx.core.view.ViewCompat.setStateDescription(row, checked ? "已开启" : "已关闭");
    }

    private void refreshSettings() {
        if (listTitle == null) return;
        setToggle(keepNotifications, config.optBoolean("disableAutoCleanNotification"));
        setToggle(wakeFrozen, config.optBoolean("includeIceBoxDisableApp"));
        setToggle(hideIcon, getPackageManager().getComponentEnabledSetting(launcher())
                == PackageManager.COMPONENT_ENABLED_STATE_DISABLED);
        selectAll.setEnabled(appListAdapter != null);
        listTitle.setText(appListAdapter == null ? "正在加载应用…" : "允许唤醒的应用");
    }

    private void toggleConfig(String key) {
        try {
            config.put(key, !config.optBoolean(key));
            updateConfig();
        } catch (JSONException e) {
            Log.e("toggleConfig", key, e);
        }
        refreshSettings();
    }

    private void toggleLauncher() {
        PackageManager pm = getPackageManager();
        boolean hidden = pm.getComponentEnabledSetting(launcher()) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        try {
            pm.setComponentEnabledSetting(launcher(), hidden ? PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                    : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        } catch (RuntimeException e) {
            Toast.makeText(this, "无法更改桌面图标", Toast.LENGTH_SHORT).show();
        }
        refreshSettings();
    }

    private void selectFcmApps() {
        if (appListAdapter == null) return;
        Set<String> selected = new HashSet<>(allowList);
        for (AppInfo app : appListAdapter.mAppList) {
            if (app.includeFcm) selected.add(app.packageName);
        }
        updateConfig(selected);
        appListAdapter.notifyDataSetChanged();
    }

    private void diagnostics() {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW).setClassName("com.google.android.gms",
                    "com.google.android.gms.gcm.GcmDiagnostics"));
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            Toast.makeText(this, "无法打开 Google Play 服务的 FCM 诊断页面", Toast.LENGTH_LONG).show();
        }
    }

    private LinearLayout group(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundResource(R.drawable.group);
        card.setClipToOutline(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(12);
        parent.addView(card, params);
        return card;
    }

    private View setting(LinearLayout parent, String label, String hint, boolean toggle, Runnable action) {
        View row = getLayoutInflater().inflate(R.layout.app_item, parent, false);
        row.setMinimumHeight(dp(58));
        row.findViewById(R.id.icon).setVisibility(View.GONE);
        ((TextView) row.findViewById(R.id.name)).setText(label);
        TextView summary = row.findViewById(R.id.packageName);
        if (hint != null) {
            summary.setText(hint);
            summary.setVisibility(View.VISIBLE);
        }
        TextView arrow = row.findViewById(R.id.includeFcm);
        arrow.setVisibility(toggle ? View.GONE : View.VISIBLE);
        arrow.setText("›");
        arrow.setTextSize(24);
        arrow.setTextColor(getColor(R.color.muted));
        row.findViewById(R.id.isAllow).setVisibility(toggle ? View.VISIBLE : View.GONE);
        row.setOnClickListener(v -> action.run());
        parent.addView(row);
        return row;
    }

    private class SettingsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return 1; }

        @NonNull @Override
        public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            LinearLayout header = new LinearLayout(MainActivity.this);
            header.setOrientation(LinearLayout.VERTICAL);
            header.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            TextView title = new TextView(MainActivity.this);
            title.setText(R.string.app_name);
            title.setTextSize(33);
            title.setTextColor(getColor(R.color.ink));
            title.setPadding(dp(16), dp(60), dp(16), dp(12));
            header.addView(title);
            LinearLayout options = group(header);
            keepNotifications = setting(options, "应用停止时保留通知", null, true,
                    () -> toggleConfig("disableAutoCleanNotification"));
            wakeFrozen = setting(options, "允许唤醒冰箱冻结的应用", null, true,
                    () -> toggleConfig("includeIceBoxDisableApp"));
            hideIcon = setting(options, "隐藏桌面图标", "隐藏后可从 LSPosed 的模块设置打开", true,
                    MainActivity.this::toggleLauncher);
            LinearLayout actions = group(header);
            setting(actions, "FCM 诊断", null, false, MainActivity.this::diagnostics);
            selectAll = setting(actions, "全选包含 FCM 的应用", null, false, MainActivity.this::selectFcmApps);
            listTitle = new TextView(MainActivity.this);
            listTitle.setTextColor(getColor(R.color.muted));
            listTitle.setTextSize(14);
            listTitle.setPadding(dp(16), dp(8), dp(16), dp(12));
            header.addView(listTitle);
            return new RecyclerView.ViewHolder(header) {};
        }

        @Override public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            refreshSettings();
        }
    }
}
