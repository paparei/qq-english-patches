package app.lostprc.extension;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.net.Uri;
import android.net.http.SslError;
import android.view.View;
import android.view.WindowManager;
import android.webkit.SslErrorHandler;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

public final class GoogleTranslate {
    private GoogleTranslate() {}

    public static void open(Context context, String text) {
        while (context instanceof ContextWrapper && !(context instanceof Activity)) {
            context = ((ContextWrapper) context).getBaseContext();
        }
        if (!(context instanceof Activity)) return;
        Activity activity = (Activity) context;
        activity.runOnUiThread(() -> {
            if (activity.isFinishing() || activity.isDestroyed()) return;
            if (text == null || text.isEmpty()) {
                Toast.makeText(activity, "No text to translate.", Toast.LENGTH_SHORT).show();
                return;
            }
            new TranslationDialog(activity).show(text);
        });
    }

    static Uri translationUri(String text) {
        return new Uri.Builder().scheme("https").authority("translate.google.com").path("/")
                .appendQueryParameter("sl", "auto").appendQueryParameter("tl", "en")
                .appendQueryParameter("text", text).appendQueryParameter("op", "translate").build();
    }

    static boolean isTranslatePage(Uri uri) {
        return "https".equals(uri.getScheme()) && "translate.google.com".equals(uri.getEncodedAuthority())
                && "/".equals(uri.getEncodedPath());
    }

    private static final class TranslationDialog extends WebViewClient implements View.OnAttachStateChangeListener {
        private final Activity activity;
        private final FrameLayout body;
        private final AlertDialog dialog;
        private final TextView status;
        private WebView web;

        TranslationDialog(Activity activity) {
            this.activity = activity;
            body = new FrameLayout(activity);
            status = new TextView(activity);
            int padding = Math.round(16 * activity.getResources().getDisplayMetrics().density);
            status.setPadding(padding, padding, padding, padding);
            status.setText("Send only the selected text to translate.google.com for translation into English?");
            body.addView(status);
            dialog = new AlertDialog.Builder(activity).setTitle("Google Translate").setView(body)
                    .setNegativeButton(android.R.string.cancel, null).setPositiveButton("Send text", null).create();
        }

        void show(String text) {
            View owner = activity.getWindow().getDecorView();
            if (!owner.isAttachedToWindow()) return;
            dialog.setOnDismissListener(ignored -> {
                owner.removeOnAttachStateChangeListener(this);
                destroyWebView();
            });
            dialog.show();
            owner.addOnAttachStateChangeListener(this);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                button.setOnClickListener(null);
                button.setVisibility(View.GONE);
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setText("Close");
                if (activity.isFinishing() || activity.isDestroyed()) {
                    dialog.dismiss();
                    return;
                }
                try {
                    web = new WebView(activity);
                } catch (RuntimeException unavailable) {
                    status.setText("Android WebView is unavailable.");
                    return;
                }
                WebSettings settings = web.getSettings();
                settings.setAllowFileAccess(false);
                settings.setAllowContentAccess(false);
                settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
                settings.setSaveFormData(false);
                settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
                // Drop new-window requests instead of opening them in this WebView.
                settings.setSupportMultipleWindows(true);
                settings.setJavaScriptEnabled(true); // Required by Google's web UI; no native bridge.
                web.setSaveEnabled(false);
                web.setWebViewClient(this);
                web.setDownloadListener((url, agent, disposition, type, size) -> {});
                status.setVisibility(View.GONE);
                body.addView(web);
                // The consent view had no text editor; allow the site's input to use the IME.
                dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
                dialog.getWindow().setLayout(dialog.getWindow().getAttributes().width,
                        WindowManager.LayoutParams.MATCH_PARENT);
                web.loadUrl(translationUri(text).toString());
            });
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return !isTranslatePage(Uri.parse(url));
        }

        @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return request.isForMainFrame() && !isTranslatePage(request.getUrl());
        }

        @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            // POST navigations do not pass through shouldOverrideUrlLoading.
            if (request.isForMainFrame() && !isTranslatePage(request.getUrl())) {
                return new WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", null, null);
            }
            return null;
        }

        @Override public void onReceivedError(WebView view, int code, String description, String url) {
            // The platform dispatches this overload for main-frame errors only.
            fail(view, "Could not load Google Translate. Check your connection and try again.");
        }

        @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
            if (request.isForMainFrame()) fail(view, "Google Translate is unavailable.");
        }

        @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            fail(view, "Could not connect securely to Google Translate.");
        }

        private void fail(WebView view, String message) {
            if (web != view) return;
            destroyWebView();
            status.setText(message);
            status.setVisibility(View.VISIBLE);
        }

        private void destroyWebView() {
            WebView view = web;
            if (view == null) return;
            web = null;
            view.stopLoading();
            body.removeView(view);
            view.clearHistory();
            view.destroy();
        }

        @Override public void onViewAttachedToWindow(View view) {}
        @Override public void onViewDetachedFromWindow(View view) { dialog.dismiss(); }
    }
}
