package ci.koro.app;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.PermissionRequest;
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
    MiseAJour maj;
    Installeur installeur;
    boolean visible;
    private boolean sortie;
    private String demandee = "";
    private Voix voix;
    private volatile String neuf = "";
    private boolean prete;
    private PermissionRequest ami;

    @Override
    protected void onCreate(Bundle etat) {
        super.onCreate(etat);
        maj = new MiseAJour(this);
        installeur = new Installeur(this);
        Rappel.ranger(this);
        demandee = pageDe(getIntent());
        WebView.setWebContentsDebuggingEnabled(true);
        web = new WebView(this);
        setContentView(web);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        voix = new Voix(this, web);
        web.addJavascriptInterface(voix, "KoroVoix");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                if (HOTE.equals(r.getUrl().getHost()) && "/index.html".equals(r.getUrl().getPath())) {
                    try {
                        return new WebResourceResponse("text/html", "utf-8", maj.page());
                    } catch (IOException e) {
                        return null;
                    }
                }
                return null;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOTE.equals(u.getHost())) return false;
                if ("https".equals(u.getScheme())) {
                    try {
                        sortir(new Intent(Intent.ACTION_VIEW, u));
                    } catch (ActivityNotFoundException e) {
                        // Pas de navigateur : on reste dans l'appli.
                    }
                }
                return true;
            }

            @Override
            public void onPageStarted(WebView v, String url, android.graphics.Bitmap i) {
                prete = false;
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                v.evaluateJavascript("window.KORO_OK===1", ok -> {
                    if ("true".equals(ok)) {
                        prete = true;
                        prevenir();
                        allerA();
                    } else if (maj.rejeter()) {
                        v.reload();
                    }
                });
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            /** Le micro pour parler à un ami : seulement pour la page Kôrô, et rien d'autre que le son. */
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                String[] l = r.getResources();
                if (!HOTE.equals(r.getOrigin().getHost()) || l.length != 1 || !PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(l[0])) {
                    r.deny();
                } else if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    r.grant(l);
                } else {
                    if (ami != null) ami.deny();
                    ami = r;
                    requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, Voix.DEMANDE_AMI);
                }
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest r) {
                if (ami == r) ami = null;
            }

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
        new Thread(() -> {
            String r = maj.chercher();
            runOnUiThread(() -> {
                neuf = r;
                prevenir();
            });
            if (maj.appli() > 0 && installeur.telecharger(maj.appli())) runOnUiThread(() -> {
                dire("koroAppli", "");
                if (visible) installeur.retour();
            });
        }).start();
    }

    private static String pageDe(Intent i) {
        String p = i == null ? null : i.getStringExtra("page");
        return p != null && p.matches("[a-z]{1,20}") ? p : "";
    }

    /** L'élève a touché un rappel : on ouvre la bonne page. */
    private void allerA() {
        if (!prete || demandee.isEmpty()) return;
        web.evaluateJavascript("location.hash='" + demandee + "'", null);
        demandee = "";
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        demandee = pageDe(i);
        allerA();
    }

    /** Ouvre une autre appli. On ne profite pas de cette sortie pour se mettre à jour : l'élève va revenir. */
    void sortir(Intent i) {
        sortie = true;
        startActivity(i);
    }

    void dire(String fonction, String texte) {
        if (!isDestroyed()) web.evaluateJavascript("window." + fonction + "&&" + fonction + "(" + org.json.JSONObject.quote(texte) + ")", null);
    }

    /** Affiche le bandeau de nouveauté, une seule fois, quand la page est prête. */
    private void prevenir() {
        if (!prete || neuf.isEmpty() || isDestroyed()) return;
        web.evaluateJavascript("window.koroMaj&&koroMaj('" + neuf + "')", null);
        neuf = "";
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
    public void onRequestPermissionsResult(int code, String[] noms, int[] reponses) {
        super.onRequestPermissionsResult(code, noms, reponses);
        boolean oui = reponses.length > 0 && reponses[0] == PackageManager.PERMISSION_GRANTED;
        if (code == Voix.DEMANDE_MICRO) voix.reponseMicro(oui);
        if (code == Voix.DEMANDE_AMI && ami != null) {
            if (oui) ami.grant(new String[] {PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            else ami.deny();
            ami = null;
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        visible = true;
        sortie = false;
    }

    @Override
    protected void onResume() {
        super.onResume();
        installeur.retour();
    }

    @Override
    protected void onStop() {
        super.onStop();
        visible = false;
        voix.silence();
        if (!sortie && attente == null && prete) web.evaluateJavascript("!!(window.koroLibre&&koroLibre())", libre -> {
            if ("true".equals(libre) && !visible) installeur.siPossibleSansDemander();
        });
    }

    @Override
    protected void onDestroy() {
        voix.fermer();
        super.onDestroy();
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
