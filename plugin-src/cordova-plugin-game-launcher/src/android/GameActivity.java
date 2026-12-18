package com.lalskomputer.gamehub;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.ConsoleMessage;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;

/**
 * Activity terpisah yang menjalankan satu game di WebView, lepas dari WebView
 * utama Cordova. Berisi semua perbaikan untuk bug "game error / layar hitam":
 *
 *  - AssetServer (http://127.0.0.1) menggantikan file:// supaya fetch/XHR,
 *    audio, dan asset case-sensitive tetap jalan (lihat AssetServer.java).
 *  - Sebelumnya game yang gagal load cuma tampil layar hitam tanpa info.
 *    Sekarang ditampilkan layar error dengan tombol "Muat ulang" dan
 *    "Kembali ke menu", plus detail error.
 *  - Shim window.cordova / StatusBar / AndroidFullScreen di-inject supaya
 *    game hasil export (mis. Construct 3 target "cordova") yang memanggil
 *    API ini secara opsional tidak melempar error dan menghentikan game.
 *  - Event "pause" / "resume" dikirim ke document saat Activity
 *    di-minimize / dibuka lagi, sesuai yang ditunggu game berbasis
 *    Construct-cordova.
 *  - console.log/warn/error dari game diteruskan ke Logcat dengan tag
 *    "GameConsole" supaya gampang melacak game mana yang bermasalah dan
 *    kenapa.
 */
public class GameActivity extends Activity {

    private static final String TAG = "GameConsole";
    public static final String EXTRA_GAME_ID = "gameId";
    public static final String EXTRA_GAME_PATH = "gamePath";

    private WebView webView;
    private AssetServer server;
    private FrameLayout errorOverlay;
    private TextView errorDetail;
    private String gameUrl;
    private String gameId;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        gameId = getIntent().getStringExtra(EXTRA_GAME_ID);
        String gamePath = getIntent().getStringExtra(EXTRA_GAME_PATH);
        if (gamePath == null || gamePath.trim().isEmpty()) {
            gamePath = "games/" + gameId + "/index.html";
        }

        try {
            server = new AssetServer(getAssets(), "www");
            server.start();
        } catch (IOException e) {
            Log.e(TAG, "Gagal start AssetServer: " + e.getMessage());
            finish();
            return;
        }

        gameUrl = "http://127.0.0.1:" + server.getPort() + "/" + gamePath;

        FrameLayout root = new FrameLayout(this);
        webView = new WebView(this);
        root.addView(webView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        buildErrorOverlay(root);
        setContentView(root);

        configureWebView();
        loadGame();
    }

    private void configureWebView() {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        }

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage cm) {
                String msg = "[" + gameId + "] " + cm.message()
                        + " (" + cm.sourceId() + ":" + cm.lineNumber() + ")";
                switch (cm.messageLevel()) {
                    case ERROR:
                        Log.e(TAG, msg);
                        break;
                    case WARNING:
                        Log.w(TAG, msg);
                        break;
                    default:
                        Log.d(TAG, msg);
                }
                return true;
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                injectShims();
                hideError();
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request.isForMainFrame()) {
                    String desc = String.valueOf(error.getDescription());
                    Log.e(TAG, "[" + gameId + "] gagal memuat halaman utama: " + desc);
                    showError("Tidak bisa memuat game.\n" + desc);
                }
            }

            // Overload lama (deprecated) tetap dijaga supaya layar error juga
            // muncul di WebView versi lama (device armv7 lawas yang API-nya
            // di bawah 23 masih memanggil overload ini, bukan yang berbasis
            // WebResourceRequest/WebResourceError di atas).
            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                super.onReceivedError(view, errorCode, description, failingUrl);
                Log.e(TAG, "[" + gameId + "] gagal memuat (legacy API): " + description);
                showError("Tidak bisa memuat game.\n" + description);
            }

            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                super.onReceivedHttpError(view, request, errorResponse);
                if (request.isForMainFrame()) {
                    Log.e(TAG, "[" + gameId + "] HTTP error " + errorResponse.getStatusCode()
                            + " untuk " + request.getUrl());
                    showError("Game tidak ditemukan (HTTP " + errorResponse.getStatusCode() + ").\n"
                            + "Periksa apakah folder game sudah lengkap di www/games/" + gameId);
                }
            }
        });
    }

    /**
     * Shim ringan supaya game export (Construct 3 "cordova", dsb) yang
     * memanggil window.cordova / StatusBar / AndroidFullScreen secara
     * opsional tidak crash hanya karena API tersebut tidak ada / belum
     * sempat dimuat.
     */
    private void injectShims() {
        String shim =
                "(function(){" +
                "try{" +
                "if(!window.cordova){window.cordova={platformId:'android',plugins:{},exec:function(s){if(s)s();}};}" +
                "if(!window.StatusBar){window.StatusBar={hide:function(){},show:function(){},overlaysWebView:function(){}," +
                "styleDefault:function(){},styleLightContent:function(){},styleBlackTranslucent:function(){}," +
                "backgroundColorByHexString:function(){}};}" +
                "if(!window.AndroidFullScreen){window.AndroidFullScreen={immersiveMode:function(s){if(s)s();}," +
                "showSystemUI:function(s){if(s)s();},showUnderStatusBar:function(s){if(s)s();}," +
                "isImmersiveModeSupported:function(s){if(s)s(true);}};}" +
                "window.addEventListener('error', function(e){" +
                "try{console.error('[GameError] '+e.message+' @ '+(e.filename||'?')+':'+e.lineno);}catch(x){}" +
                "});" +
                "document.dispatchEvent(new Event('deviceready'));" +
                "}catch(e){console.error('[ShimError] '+e.message);}" +
                "})();";
        webView.evaluateJavascript(shim, null);
    }

    private void loadGame() {
        hideError();
        webView.loadUrl(gameUrl);
    }

    private void buildErrorOverlay(FrameLayout root) {
        float density = getResources().getDisplayMetrics().density;
        int pad = (int) (24 * density);

        errorOverlay = new FrameLayout(this);
        errorOverlay.setBackgroundColor(Color.parseColor("#DD121212"));
        errorOverlay.setVisibility(View.GONE);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(pad, pad, pad, pad);

        TextView title = new TextView(this);
        title.setText("Game gagal dimuat");
        title.setTextColor(Color.WHITE);
        title.setTextSize(20);
        title.setGravity(Gravity.CENTER);

        errorDetail = new TextView(this);
        errorDetail.setTextColor(Color.parseColor("#CCCCCC"));
        errorDetail.setTextSize(14);
        errorDetail.setGravity(Gravity.CENTER);
        errorDetail.setPadding(0, pad / 2, 0, pad);

        Button retry = new Button(this);
        retry.setText("Muat ulang");
        retry.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { loadGame(); }
        });

        Button back = new Button(this);
        back.setText("Kembali ke menu");
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        backLp.topMargin = (int) (8 * density);
        back.setLayoutParams(backLp);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        box.addView(title);
        box.addView(errorDetail);
        box.addView(retry);
        box.addView(back);

        errorOverlay.addView(box, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(errorOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void showError(String message) {
        errorDetail.setText(message == null ? "Terjadi kesalahan saat memuat game." : message);
        errorOverlay.setVisibility(View.VISIBLE);
    }

    private void hideError() {
        errorOverlay.setVisibility(View.GONE);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (webView != null) {
            webView.evaluateJavascript("document.dispatchEvent(new Event('pause'));", null);
            webView.onPause();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) {
            webView.onResume();
            webView.evaluateJavascript("document.dispatchEvent(new Event('resume'));", null);
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (webView != null) {
            webView.destroy();
        }
        if (server != null) {
            server.stopServer();
        }
    }

    @Override
    public void onBackPressed() {
        if (errorOverlay.getVisibility() != View.VISIBLE && webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }
}
