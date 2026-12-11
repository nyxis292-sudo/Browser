package com.browser.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.DownloadManager;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Message;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.URLUtil;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.Toast;

import org.json.JSONArray;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends Activity {
    private static final int FG = 0xFFEEEEEE;
    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final String DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";

    private final List<Tab> tabs = new ArrayList<>();
    private Tab active;
    private boolean desktop = true;
    private LinearLayout tabRow;
    private FrameLayout content;
    private EditText urlBar;
    private Button deskBtn;
    private View customView;
    private WebChromeClient.CustomViewCallback customCb;
    private float dp;

    private class Tab {
        WebView web;
        String url = "";
        String pending;      // URL chờ tải khi tab được chọn lần đầu (tab khôi phục)
        boolean popup;       // tab do window.open tạo ra
        boolean stale;       // cần reload khi chọn (đổi chế độ mt)
        LinearLayout wrap;
        Button label, close;
    }

    // ------------------------------------------------------------------ vòng đời

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        SharedPreferences sp = getSharedPreferences("browser", MODE_PRIVATE);
        desktop = sp.getBoolean("desktop", true);
        buildUi();
        restoreTabs();
        if (b == null) handleIntent(getIntent());
        if (tabs.isEmpty()) newTab(null, true);

        // Lần đầu mở app: xin đặt làm trình duyệt mặc định
        if (!sp.getBoolean("asked_default", false)) {
            sp.edit().putBoolean("asked_default", true).apply();
            if (!isDefaultBrowser()) content.post(this::askDefaultBrowser);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onPause() {
        super.onPause();
        saveTabs();
        CookieManager.getInstance().flush();
    }

    @Override
    protected void onStop() {
        super.onStop();
        saveTabs();
    }

    @Override
    protected void onDestroy() {
        for (Tab t : tabs) {
            content.removeView(t.web);
            t.web.destroy();
        }
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            hideCustom();
        } else if (active != null && active.web.canGoBack()) {
            active.web.goBack();
        } else {
            moveTaskToBack(true); // thoát ra nhưng giữ nguyên các tab
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && customView != null) applyImmersive();
    }

    // ------------------------------------------------------------------ trình duyệt mặc định / link từ app khác

    private void handleIntent(Intent in) {
        if (in == null || !Intent.ACTION_VIEW.equals(in.getAction())) return;
        Uri d = in.getData();
        if (d == null) return;
        String sc = d.getScheme();
        if (!"http".equals(sc) && !"https".equals(sc)) return;
        String url = d.toString();
        if (active != null && active.url.isEmpty() && active.pending == null) {
            active.url = url;
            setLabel(active, url);
            urlBar.setText(url);
            active.web.loadUrl(url);
        } else {
            newTab(url, true);
        }
    }

    private boolean isDefaultBrowser() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
                return rm != null && rm.isRoleHeld(RoleManager.ROLE_BROWSER);
            }
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse("http://www.example.com"));
            ResolveInfo ri = getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null
                    && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return false;
        }
    }

    @SuppressWarnings("deprecation")
    private void askDefaultBrowser() {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_BROWSER)
                        && !rm.isRoleHeld(RoleManager.ROLE_BROWSER)) {
                    startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 1);
                    return;
                }
            }
            startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ giao diện (chỉ chữ, không nền)

    private Button btn(String text, int hDp, View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextColor(FG);
        b.setTextSize(15);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        int p = (int) (10 * dp);
        b.setPadding(p, 0, p, 0);
        b.setBackground(null);
        b.setStateListAnimator(null);
        b.setOnClickListener(l);
        b.setLayoutParams(new LinearLayout.LayoutParams(WC, (int) (hDp * dp)));
        return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        hs.addView(tabRow, new FrameLayout.LayoutParams(WC, WC));
        root.addView(hs, new LinearLayout.LayoutParams(MP, WC));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(btn("◀", 40, v -> {
            if (active != null && active.web.canGoBack()) active.web.goBack();
        }));
        bar.addView(btn("▶", 40, v -> {
            if (active != null && active.web.canGoForward()) active.web.goForward();
        }));
        bar.addView(btn("⟳", 40, v -> {
            if (active != null) active.web.reload();
        }));
        bar.addView(btn("+", 40, v -> {
            newTab(null, true);
            urlBar.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            imm.showSoftInput(urlBar, 0);
        }));

        urlBar = new EditText(this);
        urlBar.setTextColor(FG);
        urlBar.setTextSize(14);
        urlBar.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlBar.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlBar.setSelectAllOnFocus(true);
        urlBar.setBackground(null);
        int p = (int) (8 * dp);
        urlBar.setPadding(p, 0, p, 0);
        urlBar.setOnEditorActionListener((v, actionId, e) -> {
            boolean enter = e != null && e.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && e.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId == EditorInfo.IME_ACTION_GO || enter) {
                go();
                return true;
            }
            return false;
        });
        bar.addView(urlBar, new LinearLayout.LayoutParams(0, (int) (40 * dp), 1f));

        deskBtn = btn("mt", 40, v -> toggleDesktop());
        deskBtn.setTypeface(null, desktop ? Typeface.BOLD : Typeface.NORMAL);
        // Giữ lâu nút "mt" để đặt lại trình duyệt mặc định
        deskBtn.setOnLongClickListener(v -> {
            if (isDefaultBrowser()) {
                Toast.makeText(this, "Đã là trình duyệt mặc định", Toast.LENGTH_SHORT).show();
            } else {
                askDefaultBrowser();
            }
            return true;
        });
        bar.addView(deskBtn);
        root.addView(bar, new LinearLayout.LayoutParams(MP, WC));

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(MP, 0, 1f));
        setContentView(root);
    }

    // ------------------------------------------------------------------ tab

    private Tab newTab(String url, boolean select) {
        return addTab(new WebView(this), url, select);
    }

    private Tab addTab(WebView wv, String url, boolean select) {
        final Tab t = new Tab();
        t.web = wv;
        configure(t);

        t.label = btn("New", 32, v -> select(t));
        t.label.setSingleLine(true);
        t.label.setEllipsize(TextUtils.TruncateAt.END);
        t.label.setMaxWidth((int) (140 * dp));
        t.close = btn("×", 32, v -> closeTab(t));
        t.wrap = new LinearLayout(this);
        t.wrap.addView(t.label);
        t.wrap.addView(t.close);
        tabRow.addView(t.wrap);

        wv.setVisibility(View.GONE);
        content.addView(wv, new FrameLayout.LayoutParams(MP, MP));
        tabs.add(t);
        updateCloseButtons();

        if (url != null && !url.isEmpty()) {
            t.url = url;
            t.pending = url;
            setLabel(t, url);
        }
        if (select) select(t);
        return t;
    }

    private void select(Tab t) {
        active = t;
        for (Tab x : tabs) {
            boolean on = x == t;
            x.web.setVisibility(on ? View.VISIBLE : View.GONE);
            x.label.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
        urlBar.setText(t.url);
        if (t.pending != null) {
            String p = t.pending;
            t.pending = null;
            t.web.loadUrl(p);
        } else if (t.stale) {
            t.stale = false;
            t.web.reload();
        }
    }

    private void closeTab(Tab t) {
        int i = tabs.indexOf(t);
        if (i < 0) return;
        tabs.remove(t);
        tabRow.removeView(t.wrap);
        content.removeView(t.web);
        t.web.clearHistory();
        t.web.destroy();
        if (tabs.isEmpty()) {
            newTab(null, true);
        } else if (active == t) {
            select(tabs.get(Math.min(i, tabs.size() - 1)));
        }
        updateCloseButtons();
    }

    private void updateCloseButtons() {
        for (Tab t : tabs) t.close.setVisibility(tabs.size() > 1 ? View.VISIBLE : View.GONE);
    }

    private void setLabel(Tab t, String url) {
        String h = null;
        try {
            h = Uri.parse(url).getHost();
        } catch (Exception ignored) {
        }
        t.label.setText(h != null ? h : "New");
    }

    // ------------------------------------------------------------------ lưu / khôi phục tab (chỉ URL, không lưu lịch sử)

    private void saveTabs() {
        if (tabs.isEmpty()) return;
        JSONArray arr = new JSONArray();
        int idx = 0;
        for (int i = 0; i < tabs.size(); i++) {
            Tab t = tabs.get(i);
            String u = t.pending != null ? t.pending : t.web.getUrl();
            if (u == null) u = t.url;
            arr.put(u == null ? "" : u);
            if (t == active) idx = i;
        }
        getSharedPreferences("browser", MODE_PRIVATE).edit()
                .putString("tabs", arr.toString())
                .putInt("active", idx)
                .putBoolean("desktop", desktop)
                .apply();
    }

    private void restoreTabs() {
        SharedPreferences sp = getSharedPreferences("browser", MODE_PRIVATE);
        String s = sp.getString("tabs", null);
        if (s == null) return;
        try {
            JSONArray a = new JSONArray(s);
            for (int i = 0; i < a.length(); i++) newTab(a.getString(i), false);
        } catch (Exception ignored) {
        }
        if (!tabs.isEmpty()) {
            select(tabs.get(Math.max(0, Math.min(sp.getInt("active", 0), tabs.size() - 1))));
        }
    }

    // ------------------------------------------------------------------ WebView

    private void applyMode(Tab t) {
        WebSettings s = t.web.getSettings();
        s.setUserAgentString(desktop ? DESKTOP_UA : null);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(desktop);
    }

    private void toggleDesktop() {
        desktop = !desktop;
        deskBtn.setTypeface(null, desktop ? Typeface.BOLD : Typeface.NORMAL);
        for (Tab t : tabs) {
            applyMode(t);
            if (t != active) t.stale = true;
        }
        if (active != null && active.pending == null) active.web.reload();
        saveTabs();
    }

    private WebResourceResponse empty() {
        return new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0]));
    }

    private void closeIfPopup(final Tab t) {
        if (t.popup) urlBar.post(() -> closeTab(t));
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void configure(final Tab t) {
        WebView w = t.web;
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSaveFormData(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        w.setBackgroundColor(Color.TRANSPARENT);
        applyMode(t);

        w.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (!r.isForMainFrame() && AdBlock.blockedResource(r.getUrl())) return empty();
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                String sc = u.getScheme() == null ? "" : u.getScheme();
                if (sc.equals("http") || sc.equals("https")) {
                    if (AdBlock.blocked(u) && (!r.hasGesture() || t.popup)) {
                        closeIfPopup(t);
                        return true;
                    }
                    return false;
                }
                if (sc.equals("about") || sc.equals("data") || sc.equals("blob") || sc.equals("javascript")) {
                    return false;
                }
                // Chặn tự động mở app khác / scheme lạ; chỉ mở khi người dùng chủ động bấm
                if (r.hasGesture() && !t.popup) openExternal(u);
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, Bitmap icon) {
                t.url = url;
                setLabel(t, url);
                if (t == active && !urlBar.hasFocus()) urlBar.setText(url);
                if (t.popup && AdBlock.blocked(Uri.parse(url))) closeIfPopup(t);
            }

            @Override
            public void doUpdateVisitedHistory(WebView v, String url, boolean isReload) {
                t.url = url;
                if (t == active && !urlBar.hasFocus()) urlBar.setText(url);
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                t.popup = false;
                v.evaluateJavascript(AdBlock.COSMETIC_JS, null);
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            // Chặn tab tự động mở: chỉ cho mở khi có thao tác chạm của người dùng
            @Override
            public boolean onCreateWindow(WebView v, boolean isDialog, boolean isUserGesture, Message msg) {
                if (!isUserGesture) return false;
                WebView nw = new WebView(MainActivity.this);
                Tab nt = addTab(nw, null, true);
                nt.popup = true;
                ((WebView.WebViewTransport) msg.obj).setWebView(nw);
                msg.sendToTarget();
                return true;
            }

            @Override
            public void onCloseWindow(WebView window) {
                for (final Tab x : new ArrayList<>(tabs)) {
                    if (x.web == window) urlBar.post(() -> closeTab(x));
                }
            }

            // Toàn màn hình video: cho phép xoay cả dọc lẫn ngang
            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                if (customView != null) {
                    cb.onCustomViewHidden();
                    return;
                }
                customView = view;
                customCb = cb;
                view.setBackgroundColor(Color.BLACK);
                ((FrameLayout) getWindow().getDecorView())
                        .addView(view, new FrameLayout.LayoutParams(MP, MP));
                enterFullscreen();
            }

            @Override
            public void onHideCustomView() {
                hideCustom();
            }

            @Override
            public Bitmap getDefaultVideoPoster() {
                return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            }
        });

        w.setDownloadListener((url, ua, cd, mime, len) -> {
            try {
                DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(url));
                String name = URLUtil.guessFileName(url, cd, mime);
                String cookie = CookieManager.getInstance().getCookie(url);
                if (cookie != null) rq.addRequestHeader("Cookie", cookie);
                if (ua != null) rq.addRequestHeader("User-Agent", ua);
                rq.setMimeType(mime);
                rq.setTitle(name);
                rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name);
                ((DownloadManager) getSystemService(DOWNLOAD_SERVICE)).enqueue(rq);
                Toast.makeText(this, "Đang tải: " + name, Toast.LENGTH_SHORT).show();
            } catch (Exception e) {
                openExternal(Uri.parse(url));
            }
        });
    }

    // ------------------------------------------------------------------ toàn màn hình

    private void hideCustom() {
        if (customView == null) return;
        ((FrameLayout) getWindow().getDecorView()).removeView(customView);
        customView = null;
        WebChromeClient.CustomViewCallback cb = customCb;
        customCb = null;
        if (cb != null) cb.onCustomViewHidden();
        exitFullscreen();
    }

    @SuppressWarnings("deprecation")
    private void applyImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    private void enterFullscreen() {
        // FULL_SENSOR: xoay theo cảm biến, cả dọc lẫn ngang (kể cả khi tắt khóa xoay hệ thống)
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        applyImmersive();
    }

    @SuppressWarnings("deprecation")
    private void exitFullscreen() {
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_DEFAULT;
            getWindow().setAttributes(lp);
        }
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
    }

    // ------------------------------------------------------------------ tiện ích

    private void go() {
        if (active == null) return;
        String v = urlBar.getText().toString().trim();
        if (v.isEmpty()) return;
        String url;
        String low = v.toLowerCase();
        if (low.startsWith("http://") || low.startsWith("https://") || low.startsWith("about:")) {
            url = v;
        } else if (v.contains(" ") || (!v.contains(".") && !low.startsWith("localhost"))) {
            url = "https://www.google.com/search?q=" + Uri.encode(v);
        } else {
            url = "https://" + v;
        }
        active.pending = null;
        active.url = url;
        setLabel(active, url);
        active.web.loadUrl(url);
        urlBar.clearFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(urlBar.getWindowToken(), 0);
    }

    private void openExternal(Uri u) {
        try {
            Intent i;
            if ("intent".equals(u.getScheme())) {
                i = Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME);
                i.setComponent(null);
                i.setSelector(null);
            } else {
                i = new Intent(Intent.ACTION_VIEW, u);
            }
            i.addCategory(Intent.CATEGORY_BROWSABLE);
            startActivity(i);
        } catch (Exception ignored) {
        }
    }
}
