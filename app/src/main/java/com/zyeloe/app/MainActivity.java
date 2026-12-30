package com.zyeloe.app;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.CookieManager;
import android.webkit.WebView;
import android.webkit.WebViewClient;

public class MainActivity extends Activity {
    private WebView web;
    private static final String HOME = "https://zyeloe.com";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                remember(url);
            }
        });
        setContentView(web);
        web.loadUrl(getPreferences(MODE_PRIVATE).getString("lastUrl", HOME));
    }

    private void remember(String url) {
        if (url != null && url.startsWith("https://")) {
            getPreferences(MODE_PRIVATE).edit().putString("lastUrl", url).apply();
        }
    }

    @Override
    protected void onPause() {
        remember(web.getUrl());
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
