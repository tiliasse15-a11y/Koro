package ci.koro.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import java.util.ArrayList;
import java.util.Locale;
import org.json.JSONObject;

/** La voix de Kôrô : lit à voix haute et écoute les réponses, avec les outils du téléphone. */
final class Voix implements RecognitionListener {
    static final int DEMANDE_MICRO = 2;
    static final int DEMANDE_AMI = 3;
    private final MainActivity a;
    private final WebView web;
    private TextToSpeech tts;
    private boolean prete;
    private boolean fermee;
    private String attente;
    private String langueAttente;
    private SpeechRecognizer micro;
    private int numero;

    Voix(MainActivity a, WebView web) {
        this.a = a;
        this.web = web;
    }

    private void page(String fonction, String texte) {
        if (!fermee) web.evaluateJavascript("window." + fonction + "&&" + fonction + "(" + JSONObject.quote(texte) + ")", null);
    }

    @JavascriptInterface
    public void parler(String texte, String langue) {
        a.runOnUiThread(() -> {
            if (fermee || texte == null) return;
            if (tts == null) {
                attente = texte;
                langueAttente = langue;
                tts = new TextToSpeech(a, etat -> a.runOnUiThread(() -> {
                    if (fermee) return;
                    if (etat != TextToSpeech.SUCCESS) {
                        tts.shutdown();
                        tts = null;
                        page("koroVoixErreur", "La voix n’est pas disponible sur ce téléphone.");
                        return;
                    }
                    prete = true;
                    tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                        @Override public void onStart(String id) { }
                        @Override public void onDone(String id) { finie(id); }
                        @Override public void onError(String id) { finie(id); }
                    });
                    if (attente != null) lire(attente, langueAttente);
                    attente = null;
                }));
            } else if (!prete) {
                attente = texte;
                langueAttente = langue;
            } else {
                lire(texte, langue);
            }
        });
    }

    /** Prévient la page que Kôrô a fini de parler, pour que l'élève puisse répondre aussitôt. */
    private void finie(String id) {
        a.runOnUiThread(() -> {
            if (("koro" + numero).equals(id)) page("koroFini", "");
        });
    }

    /** Dit à la page que cette version sait tenir une conversation. */
    @JavascriptInterface
    public boolean continu() {
        return true;
    }

    /** Dit à la page que cette version sait faire parler deux amis ensemble. */
    @JavascriptInterface
    public boolean amis() {
        return true;
    }

    /** Pose un rappel sur le téléphone. quand est en millisecondes. */
    @JavascriptInterface
    public void rappel(int id, String quand, String titre, String texte, String page) {
        a.runOnUiThread(() -> {
            if (android.os.Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                a.requestPermissions(new String[] {Manifest.permission.POST_NOTIFICATIONS}, 4);
            try {
                Rappel.poser(a, id, Long.parseLong(quand), titre, texte, page);
            } catch (NumberFormatException e) {
                android.util.Log.w("Koro", "rappel", e);
            }
        });
    }

    /** L'élève accepte d'installer la nouvelle appli. */
    @JavascriptInterface
    public void installer() {
        a.runOnUiThread(() -> a.installeur.installer());
    }

    /** Ouvre l'appli Wave pour payer. Répond faux si elle n'est pas installée. */
    @JavascriptInterface
    public boolean wave() {
        Intent i = a.getPackageManager().getLaunchIntentForPackage("com.wave.personal");
        if (i == null) return false;
        a.runOnUiThread(() -> a.sortir(i));
        return true;
    }

    /** Garde l'écran allumé pendant un appel. */
    @JavascriptInterface
    public void veille(boolean oui) {
        a.runOnUiThread(() -> web.setKeepScreenOn(oui));
    }

    private void lire(String texte, String langue) {
        int r = tts.setLanguage("en".equals(langue) ? Locale.UK : Locale.FRANCE);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            page("koroVoixErreur", "Installe la voix française dans les réglages de ton téléphone, à la rubrique Synthèse vocale.");
            return;
        }
        tts.setSpeechRate(0.95f);
        tts.speak(texte.substring(0, Math.min(texte.length(), 3900)), TextToSpeech.QUEUE_FLUSH, null, "koro" + (++numero));
    }

    @JavascriptInterface
    public void taire() {
        a.runOnUiThread(this::silence);
    }

    void silence() {
        attente = null;
        numero++;
        if (prete) tts.stop();
        if (micro != null) micro.cancel();
    }

    @JavascriptInterface
    public void ecouter() {
        a.runOnUiThread(() -> {
            if (fermee) return;
            if (!SpeechRecognizer.isRecognitionAvailable(a)) {
                page("koroVoixErreur", "Ton téléphone ne sait pas écouter. Touche ta réponse.");
            } else if (a.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                a.requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, DEMANDE_MICRO);
            } else {
                demarrer();
            }
        });
    }

    void reponseMicro(boolean oui) {
        if (oui) demarrer();
        else page("koroVoixErreur", "Sans le micro, touche ta réponse. Tu peux l’autoriser dans les réglages.");
    }

    private void demarrer() {
        if (prete) tts.stop();
        if (micro == null) {
            micro = SpeechRecognizer.createSpeechRecognizer(a);
            micro.setRecognitionListener(this);
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        i.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L);
        i.putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L);
        micro.startListening(i);
    }

    @Override
    public void onResults(Bundle b) {
        ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        page("koroEntendu", l == null || l.isEmpty() ? "" : l.get(0));
    }

    @Override
    public void onError(int e) {
        if (e == SpeechRecognizer.ERROR_NO_MATCH || e == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) page("koroEntendu", "");
        else if (e == SpeechRecognizer.ERROR_NETWORK || e == SpeechRecognizer.ERROR_NETWORK_TIMEOUT || e == SpeechRecognizer.ERROR_SERVER)
            page("koroVoixErreur", "Répondre à la voix demande internet sur ce téléphone. Touche ta réponse.");
        else {
            if (micro != null) micro.destroy();
            micro = null;
            page("koroVoixErreur", "Le micro n’a pas marché. Réessaie ou touche ta réponse.");
        }
    }

    void fermer() {
        fermee = true;
        if (tts != null) tts.shutdown();
        if (micro != null) micro.destroy();
    }

    @Override public void onReadyForSpeech(Bundle b) { }
    @Override public void onBeginningOfSpeech() { }
    @Override public void onRmsChanged(float v) { }
    @Override public void onBufferReceived(byte[] b) { }
    @Override public void onEndOfSpeech() { }
    @Override
    public void onPartialResults(Bundle b) {
        ArrayList<String> l = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        if (l != null && !l.isEmpty() && !l.get(0).isEmpty()) page("koroPartiel", l.get(0));
    }

    @Override public void onEvent(int t, Bundle b) { }
}
