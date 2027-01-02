package ci.koro.app;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;

/** Télécharge la nouvelle appli et l'installe. Android refuse toute appli qui n'a pas la même signature. */
final class Installeur {
    private static final String SOURCE = "https://github.com/tiliasse15-a11y/Koro/releases/download/v1.%d/Koro.apk";
    private static final int MAX = 60 * 1024 * 1024;
    private static WeakReference<MainActivity> ecran = new WeakReference<>(null);
    private final MainActivity a;
    private volatile File pret;
    private boolean enCours;

    Installeur(MainActivity a) {
        this.a = a;
        ecran = new WeakReference<>(a);
    }

    /** À appeler hors du fil principal. Vrai quand la version n est sur le téléphone, prête à installer. */
    boolean telecharger(int n) {
        File f = new File(a.getCacheDir(), "koro-" + n + ".apk");
        File[] vieux = a.getCacheDir().listFiles((d, nom) -> nom.matches("koro-\\d+\\.(apk|tmp)") && !nom.equals(f.getName()));
        if (vieux != null) for (File v : vieux) v.delete();
        if (!f.exists()) {
            File tmp = new File(a.getCacheDir(), "koro-" + n + ".tmp");
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(String.format(java.util.Locale.ROOT, SOURCE, n)).openConnection();
                h.setConnectTimeout(15000);
                h.setReadTimeout(30000);
                try {
                    if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
                    int total = 0;
                    try (InputStream i = h.getInputStream(); OutputStream o = new FileOutputStream(tmp)) {
                        byte[] t = new byte[16384];
                        for (int k; (k = i.read(t)) > 0; ) {
                            total += k;
                            if (total > MAX) throw new IOException("trop gros");
                            o.write(t, 0, k);
                        }
                    }
                    if (h.getContentLength() > 0 && total != h.getContentLength()) throw new IOException("incomplet");
                } finally {
                    h.disconnect();
                }
                if (a.getPackageManager().getPackageArchiveInfo(tmp.getPath(), 0) == null || !tmp.renameTo(f)) throw new IOException("illisible");
            } catch (Exception e) {
                android.util.Log.w("Koro", "nouvelle appli", e);
                tmp.delete();
                return false;
            }
        }
        pret = f;
        return true;
    }

    private boolean permis() {
        return Build.VERSION.SDK_INT < 26 || a.getPackageManager().canRequestPackageInstalls();
    }

    /** L'élève a appuyé sur Installer. La première fois, Android demande d'autoriser Kôrô. */
    void installer() {
        if (pret == null) {
            int n = a.maj.appli();
            a.dire("koroInstalle", "Je télécharge la nouvelle version…");
            new Thread(() -> {
                boolean ok = n > 0 && telecharger(n);
                a.runOnUiThread(() -> {
                    if (ok) installer();
                    else a.dire("koroInstalle", "Le téléchargement n’a pas marché. Vérifie ton internet et réessaie.");
                });
            }).start();
            return;
        }
        if (!permis()) {
            attend(true);
            a.dire("koroInstalle", "Autorise Kôrô à installer sa mise à jour, puis reviens ici.");
            try {
                a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName())));
            } catch (android.content.ActivityNotFoundException e) {
                a.dire("koroInstalle", "Ton téléphone ne veut pas ouvrir ce réglage. Télécharge l’appli avec le lien.");
            }
            return;
        }
        a.dire("koroInstalle", "J’installe… Kôrô va se fermer. Rouvre-le ensuite.");
        lancer();
    }

    /** Gardé sur le téléphone : Android 11 ferme l'appli quand on donne l'autorisation. */
    private void attend(boolean oui) {
        a.getPreferences(Context.MODE_PRIVATE).edit().putBoolean("accord", oui).commit();
    }

    void retour() {
        if (!a.getPreferences(Context.MODE_PRIVATE).getBoolean("accord", false) || pret == null) return;
        attend(false);
        if (permis()) installer();
        else a.dire("koroInstalle", "Sans cette autorisation, Android bloque l’installation. Tu peux réessayer.");
    }

    /** Android 12 et plus : mise à jour sans rien demander, quand l'élève a quitté Kôrô. */
    void siPossibleSansDemander() {
        if (Build.VERSION.SDK_INT >= 31 && pret != null && permis()) lancer();
    }

    private void lancer() {
        File f = pret;
        if (f == null || enCours) return;
        enCours = true;
        new Thread(() -> {
            PackageInstaller p = a.getPackageManager().getPackageInstaller();
            int id = -1;
            try {
                for (PackageInstaller.SessionInfo s : p.getMySessions()) p.abandonSession(s.getSessionId());
                PackageInstaller.SessionParams r = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                r.setAppPackageName(a.getPackageName());
                r.setSize(f.length());
                if (Build.VERSION.SDK_INT >= 31) r.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                id = p.createSession(r);
                try (PackageInstaller.Session s = p.openSession(id)) {
                    try (InputStream i = new FileInputStream(f); OutputStream o = s.openWrite("koro", 0, f.length())) {
                        byte[] t = new byte[65536];
                        for (int k; (k = i.read(t)) > 0; ) o.write(t, 0, k);
                        s.fsync(o);
                    }
                    Intent q = new Intent(a, Retour.class);
                    s.commit(PendingIntent.getBroadcast(a, id, q, PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0)).getIntentSender());
                }
            } catch (Exception e) {
                android.util.Log.w("Koro", "installation", e);
                if (id >= 0) try { p.abandonSession(id); } catch (Exception x) { /* déjà fermée */ }
                fini("L’installation n’a pas marché. Télécharge l’appli avec le lien.");
            }
        }).start();
    }

    private void fini(String message) {
        enCours = false;
        a.runOnUiThread(() -> a.dire("koroInstalle", message));
    }

    /** Reçoit la réponse d'Android. */
    public static final class Retour extends BroadcastReceiver {
        @Override
        public void onReceive(Context c, Intent q) {
            MainActivity a = ecran.get();
            int etat = q.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            android.util.Log.i("Koro", "installation " + etat + " " + q.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
            if (etat == PackageInstaller.STATUS_SUCCESS || a == null || a.installeur == null) return;
            if (etat == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent demande = q.getParcelableExtra(Intent.EXTRA_INTENT);
                a.installeur.enCours = false;
                if (demande != null && a.visible) a.startActivity(demande);
                return;
            }
            a.installeur.fini(etat == PackageInstaller.STATUS_FAILURE_ABORTED ? "Installation annulée. Tu peux réessayer."
                : etat == PackageInstaller.STATUS_FAILURE_STORAGE ? "Il n’y a plus assez de place sur ton téléphone."
                : "L’installation n’a pas marché. Télécharge l’appli avec le lien.");
        }
    }
}
