package ci.koro.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import org.json.JSONObject;

/** Les rappels choisis par l'élève, comme l'examen du samedi. Rien ne passe par internet. */
public final class Rappel extends BroadcastReceiver {
    private static final String CANAL = "rappels";

    private static SharedPreferences memoire(Context c) {
        return c.getSharedPreferences("rappels", Context.MODE_PRIVATE);
    }

    private static PendingIntent alarme(Context c, String id) {
        return PendingIntent.getBroadcast(c, Integer.parseInt(id), new Intent(c, Rappel.class).setAction("ci.koro.app.RAPPEL").putExtra("id", id), PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    static void poser(Context c, int id, long quand, String titre, String texte, String page) {
        if (id < 0 || id > 20 || quand > System.currentTimeMillis() + 40L * 86400000 || !page.matches("[a-z]{1,20}")) return;
        try {
            memoire(c).edit().putString("" + id, new JSONObject().put("t", quand).put("a", titre).put("b", texte).put("p", page).toString()).apply();
        } catch (org.json.JSONException e) {
            return;
        }
        ranger(c);
    }

    /** Repose toutes les alarmes : Android les oublie au redémarrage et à la mise à jour. */
    static void ranger(Context c) {
        AlarmManager m = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        for (String id : memoire(c).getAll().keySet()) {
            try {
                long t = new JSONObject(memoire(c).getString(id, "{}")).getLong("t");
                if (t < System.currentTimeMillis() - 3600000) memoire(c).edit().remove(id).apply();
                else m.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, alarme(c, id));
            } catch (Exception e) {
                memoire(c).edit().remove(id).apply();
            }
        }
    }

    @Override
    public void onReceive(Context c, Intent i) {
        String id = i.getStringExtra("id");
        if (!"ci.koro.app.RAPPEL".equals(i.getAction()) || id == null) {
            ranger(c);
            return;
        }
        String s = memoire(c).getString(id, null);
        if (s == null) return;
        memoire(c).edit().remove(id).apply();
        try {
            JSONObject j = new JSONObject(s);
            NotificationManager n = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= 26) {
                n.createNotificationChannel(new NotificationChannel(CANAL, "Rappels de Kôrô", NotificationManager.IMPORTANCE_HIGH));
                b = new Notification.Builder(c, CANAL);
            } else {
                b = new Notification.Builder(c).setPriority(Notification.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL);
            }
            Intent o = new Intent(c, MainActivity.class).putExtra("page", j.getString("p")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            n.notify(Integer.parseInt(id), b.setSmallIcon(R.drawable.cloche).setColor(0xFF5B21C9).setContentTitle(j.getString("a")).setContentText(j.getString("b")).setAutoCancel(true)
                .setContentIntent(PendingIntent.getActivity(c, Integer.parseInt(id), o, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)).build());
        } catch (Exception e) {
            android.util.Log.w("Koro", "rappel", e);
        }
    }
}
