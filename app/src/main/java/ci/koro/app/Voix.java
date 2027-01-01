package ci.koro.app;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import java.util.ArrayList;
import java.util.Locale;
import org.json.JSONObject;

/** La voix de Kôrô : lit à voix haute et écoute les réponses, avec les outils du téléphone. */
final class Voix implements RecognitionListener {
    static final int DEMANDE_MICRO = 2;
    private final MainActivity a;
    private final WebView web;
    private TextToSpeech tts;
    private boolean prete;
    private boolean fermee;
    private String attente;
    private String langueAttente;
    private SpeechRecognizer micro;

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

    private void lire(String texte, String langue) {
        int r = tts.setLanguage("en".equals(langue) ? Locale.UK : Locale.FRANCE);
        if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) {
            page("koroVoixErreur", "Installe la voix française dans les réglages de ton téléphone, à la rubrique Synthèse vocale.");
            return;
        }
        tts.setSpeechRate(0.95f);
        tts.speak(texte.substring(0, Math.min(texte.length(), 3900)), TextToSpeech.QUEUE_FLUSH, null, "koro");
    }

    @JavascriptInterface
    public void taire() {
        a.runOnUiThread(this::silence);
    }

    void silence() {
        attente = null;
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
        else page("koroVoixErreur", "Le micro n’a pas marché. Réessaie ou touche ta réponse.");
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
    @Override public void onPartialResults(Bundle b) { }
    @Override public void onEvent(int t, Bundle b) { }
}
