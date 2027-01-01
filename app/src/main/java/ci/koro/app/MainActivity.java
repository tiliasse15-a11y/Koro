package ci.koro.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.IOException;

/** Affiche la page Kôrô rangée dans l'appli, donc sans connexion. */
public class MainActivity extends Activity {
    private static final String HOTE = "koro.invalid";
    private WebView web;
    private ValueCallback<Uri[]> attente;

    @Override
    protected void onCreate(Bundle etat) {
        super.onCreate(etat);
        web = new WebView(this);
        setContentView(web);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (HOTE.equals(r.getUrl().getHost()) && "/index.html".equals(r.getUrl().getPath())) {
                    try {
                        return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
                    } catch (IOException e) {
                        return null;
                    }
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return !HOTE.equals(r.getUrl().getHost());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> retour, FileChooserParams p) {
                if (attente != null) attente.onReceiveValue(null);
                attente = retour;
                try {
                    startActivityForResult(p.createIntent(), 1);
                    return true;
                } catch (ActivityNotFoundException e) {
                    attente = null;
                    return false;
                }
            }
        });
        if (etat == null || web.restoreState(etat) == null) web.loadUrl("https://" + HOTE + "/index.html");
    }

    @Override
    protected void onActivityResult(int code, int resultat, Intent donnees) {
        super.onActivityResult(code, resultat, donnees);
        if (code == 1 && attente != null) {
            attente.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(resultat, donnees));
            attente = null;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle etat) {
        super.onSaveInstanceState(etat);
        web.saveState(etat);
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
