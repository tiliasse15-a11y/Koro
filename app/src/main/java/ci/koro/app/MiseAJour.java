package ci.koro.app;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import org.json.JSONObject;

/** Va chercher la dernière page de Kôrô sur GitHub et la garde sur le téléphone. */
final class MiseAJour {
    private static final String BASE = "https://raw.githubusercontent.com/tiliasse15-a11y/Koro/main/";
    private static final int MAX = 8 * 1024 * 1024;
    private final Context c;
    private final SharedPreferences p;
    private final int fournie;
    private int appli;

    MiseAJour(Context c) {
        this.c = c;
        p = c.getSharedPreferences("maj", Context.MODE_PRIVATE);
        int v = 0;
        try (InputStream i = c.getAssets().open("maj.json")) {
            v = new JSONObject(new String(lire(i), "UTF-8")).getInt("version");
        } catch (Exception e) {
            // On garde 0 : toute page en ligne sera plus récente.
        }
        fournie = v;
    }

    private File fichier(int v) {
        return new File(c.getFilesDir(), "page-" + v + ".html");
    }

    private int recue() {
        int v = p.getInt("version", 0);
        return v > fournie && fichier(v).exists() ? v : 0;
    }

    /** La page la plus récente : celle reçue, sinon celle livrée avec l'appli. */
    InputStream page() throws IOException {
        int v = recue();
        return v > 0 ? new FileInputStream(fichier(v)) : c.getAssets().open("index.html");
    }

    /** La page reçue ne démarre pas : on revient à celle de l'appli. */
    boolean rejeter() {
        int v = recue();
        if (v == 0) return false;
        fichier(v).delete();
        p.edit().remove("version").putInt("refusee", v).commit();
        return true;
    }

    /** Numéro de la nouvelle appli en ligne, ou 0. Connu après chercher(). */
    int appli() {
        return appli;
    }

    /** Renvoie "page", "apk" ou "" s'il n'y a rien de neuf. À appeler hors du fil principal. */
    String chercher() {
        try {
            JSONObject j = new JSONObject(new String(telecharger("maj.json"), "UTF-8"));
            int v = j.getInt("version");
            int n = j.optInt("apk", 0);
            appli = n > c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionCode ? n : 0;
            String reponse = appli > 0 ? "apk" : "";
            int avant = recue();
            if (v <= Math.max(fournie, avant) || v == p.getInt("refusee", 0)) return reponse;
            byte[] page = telecharger(j.getString("page"));
            StringBuilder h = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(page)) h.append(String.format("%02x", b));
            if (!h.toString().equals(j.getString("sha256"))) throw new IOException("page incomplete");
            File tmp = new File(c.getFilesDir(), "page.tmp");
            try (FileOutputStream o = new FileOutputStream(tmp)) {
                o.write(page);
                o.getFD().sync();
            }
            if (!tmp.renameTo(fichier(v))) return reponse;
            p.edit().putInt("version", v).commit();
            if (avant > 0) fichier(avant).delete();
            return "page";
        } catch (Exception e) {
            android.util.Log.w("Koro", "mise a jour", e);
            return "";
        }
    }

    private static byte[] telecharger(String chemin) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(BASE + chemin).openConnection();
        h.setConnectTimeout(15000);
        h.setReadTimeout(30000);
        try {
            if (h.getResponseCode() != 200) throw new IOException("HTTP " + h.getResponseCode());
            try (InputStream i = h.getInputStream()) {
                return lire(i);
            }
        } finally {
            h.disconnect();
        }
    }

    private static byte[] lire(InputStream i) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        byte[] t = new byte[16384];
        for (int n; (n = i.read(t)) > 0; ) {
            o.write(t, 0, n);
            if (o.size() > MAX) throw new IOException("trop gros");
        }
        return o.toByteArray();
    }
}
